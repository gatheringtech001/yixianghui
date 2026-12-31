import { createHash, randomUUID } from 'node:crypto';
import { open, readFile, rename, unlink, writeFile } from 'node:fs/promises';
import { isAbsolute } from 'node:path';

export const START = '<!-- YXH_PUBLISHED_QUOTES_START -->';
export const END = '<!-- YXH_PUBLISHED_QUOTES_END -->';
export const DEFAULT_QUOTE_STATE = '/var/lib/yixianghui-knowledge/published-quotes.json';
const frontmatter = /^(?:\uFEFF)?---[ \t]*\r?\n[\s\S]*?^---[ \t]*(?:\r?\n|$)/mu;
const header = '【住宿价目表】\n| 房型条件 | 入住时长 | 人数 | 房型面积 | 餐标条件 | 适用条件 | 住宿报价 |\n| --- | --- | --- | --- | --- | --- | --- |';
const exactId = /^[A-Za-z0-9_-]{1,256}$/u;
const reserved = /YXH_PUBLISHED_QUOTES_(?:START|END)/u;
const safeCell = /^[^\p{Cc}\p{Cf}<>＜＞|｜]{1,250}$/u;
const positiveId = value => /^[1-9]\d{0,14}$/u.test(String(value));
const decimal = value => {
  const text = String(value);
  if (!/^\d{1,8}(?:\.\d{1,2})?$/u.test(text) || Number(text) <= 0) throw new Error('invalid positive CNY amount');
  return String(Number(text));
};
const key = value => String(value ?? '').normalize('NFKC').replace(/\p{White_Space}+/gu, '');
const active = value => ['1', 1].includes(value.status);
const listed = value => value.goodsType === 'hotel' && active(value);
const civilToday = now => new Date(+now + 8 * 3_600_000).toISOString().slice(0, 10);

function date(value) {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/u.test(value)
      || !Number.isFinite(Date.parse(value)) || new Date(value).toISOString().slice(0, 10) !== value) {
    throw new Error('invalid policy date');
  }
  return value;
}
function timestamp(value) {
  const parts = /^(\d{4}-\d{2}-\d{2})[ T]([01]\d|2[0-3]):([0-5]\d):([0-5]\d)$/u.exec(value);
  if (!parts) throw new Error('invalid SKU validity timestamp');
  return Date.parse(date(parts[1]) + 'T' + parts.slice(2).join(':') + '+08:00');
}
function enabled(value, now) {
  return active(value) && (!value.validTime || timestamp(value.validTime) <= +now)
    && (!value.invalidTime || timestamp(value.invalidTime) > +now);
}
function label(value) {
  const text = String(value ?? '').trim();
  if (!safeCell.test(text) || reserved.test(text)
      || /(?:[¥￥]|\d\s*元|\d\s*\/(?:人|间|晚|日|天))/u.test(text)) throw new Error('unsafe tariff label');
  return text;
}
function roomLabel(value) {
  // Explicit occupancy belongs to the child package. A room group's
  // capacity/range is not an additional requirement for its different tiers.
  let text = String(value ?? '').split(/[|｜]/u)[0].trim();
  if (!/^(?:[单双三四两]|\d)[人位]一间$/u.test(text)) {
    text = text.replace(/[（(](?:住|固定)?(?:[一二两三四五六七八九十\d]+(?:[-–—至][一二两三四五六七八九十\d]+)?人)(?:一间|\/间|入住)?[)）]/gu, '')
      .replace(/[（(]((?:[一二两三四五六七八九十\d]+)人一间)[・·，、]([^）)]+)[）)]/gu, '（$2）')
      .replace(/(?:·\s*)?(?:[一二两三四五六七八九十]+|(?<![.\d])\d+)(?:[-–—至][一二两三四五六七八九十\d]+)?人(?:一间|住)$/u, '')
      .replace(/·\s*\d+人$/u, '')
      .replace(/[（(]主卧\d+人\+大卧\d+人\+小卧\d+人[；;]固定\d+人总价[）)]$/u, '');
  }
  const area = /\d+(?:\.\d+)?(?:㎡|平方米|m2|平(?=[)）]|$))/u.exec(text)?.[0] ?? '';
  if (area) text = text.replace(area, '').replace(/[（(]\s*[）)]/gu, '');
  return { room: label(text), area };
}
const mealLabels = new Map([
  ['一日三餐', '含三餐'], ['三餐', '含三餐'], ['三餐（早餐、午餐、晚餐）', '含三餐'],
  ['早餐', '含早餐'], ['只含早', '只含早餐'], ['仅含早', '只含早餐'],
  ['一早一正', '含一早一正'],
  ['含三餐；原文注明双人早餐、中餐、宵夜（19:00–22:30）', '含三餐（早餐中餐宵夜）'],
  ['含餐费卡储值权益；可按需刷卡用餐或自行做饭，非固定餐次', '餐卡非固定餐次'],
]);
const recognizedMeals = /^(?:含三餐|含早餐|只含早餐|不含餐|含餐)$/u;
const displayDate = value => {
  const [year, month, day] = value.split('-');
  return `${year}年${Number(month)}月${Number(day)}日`;
};
function termsOf(policy, today) {
  const start = policy.stayStart == null ? '' : date(policy.stayStart);
  const end = policy.stayEnd == null ? '' : date(policy.stayEnd);
  if (start && end && start > end) throw new Error('inverted stay window');
  const exclusions = policy.excludedStayRanges ?? [];
  if (!Array.isArray(exclusions)) throw new Error('invalid excluded stay ranges');
  const exclusionsText = [];
  for (const range of exclusions) {
    const from = date(range?.start), until = date(range?.end);
    if (from > until) throw new Error('inverted exclusion window');
    if (until >= today) exclusionsText.push(`不含${displayDate(from)}至${displayDate(until)}`);
  }
  const rangeText = (from, until) => displayDate(from) + '至' + (from.slice(0,4) === until.slice(0,4)
    ? displayDate(until).slice(5) : displayDate(until));
  const window = start && end ? rangeText(start, end)
    : start ? displayDate(start) + '起' : end ? displayDate(end) + '截止' : '';
  const note = policy.eligibilityNotice;
  if (note != null && typeof note !== 'string') throw new Error('invalid eligibility notice');
  // Keep original policy evidence in the sidecar/receipt, not in the quote
  // text: it frequently contains separate charges and additional prices.
  // Any unstructured notice is visibly marked as requiring confirmation.
  const reminders = [];
  if (/至少1人满50岁/u.test(note ?? '')) reminders.push('至少1人满50岁');
  if (/75岁以上需陪同/u.test(note ?? '')) reminders.push('75岁以上需陪同');
  if (/春节期间不接待(?:含餐旅居客户|旅居客人)|春节不接短住/u.test(note ?? '')) reminders.push('春节不适用');
  if (/暑期至少15天起订/u.test(note ?? '')) reminders.push('暑期至少15天起订');
  if (/仅适用于非暑期/u.test(note ?? '')) reminders.push('仅非暑期');
  if (/原文注明非节假日价格/u.test(note ?? '')) reminders.push('限非节假日');
  if (/淡旺季两段价/u.test(note ?? '')) reminders.push('淡旺季待核');
  const checkIn = /须(\d{4}-\d{2}-\d{2})前入住/u.exec(note ?? '');
  if (checkIn) reminders.push(`须${displayDate(date(checkIn[1]))}前入住`);
  return { end, terms: [window, ...exclusionsText, ...reminders].filter(Boolean).join('，'),
    notice: (note ?? '').trim() };
}

export function extractQuotes(goods, now = new Date()) {
  if (!listed(goods) || !positiveId(goods.goodsId) || !Array.isArray(goods.optionList)) throw new Error('not a published hotel detail');
  const skus = new Map();
  for (const sku of goods.optionList) {
    if (String(sku.goodsId) !== String(goods.goodsId) || !positiveId(sku.skuId) || skus.has(String(sku.skuId))) {
      throw new Error('cross-goods or duplicate SKU identity');
    }
    skus.set(String(sku.skuId), sku);
  }
  const rows = [], excluded = [];
  for (const [skuId, sku] of skus) {
    if (String(sku.skuType) !== '202') continue;
    const skip = reason => excluded.push({ skuId: Number(skuId), reason });
    if (!enabled(sku, now)) { skip('sku-not-active'); continue; }
    const parent = skus.get(String(sku.parSkuId));
    if (String(parent?.skuType) !== '200' || String(parent.parSkuId) !== '0') throw new Error(`SKU ${skuId}: missing room parent`);
    if (!enabled(parent, now)) { skip('room-not-active'); continue; }
    const options = sku.options ?? [];
    if (!Array.isArray(options) || options.some(o => String(o.goodsId) !== String(goods.goodsId)
        || String(o.skuId) !== skuId)) throw new Error(`SKU ${skuId}: cross-goods option`);
    const pick = type => {
      const found = options.filter(o => String(o.optionType) === type && enabled(o, now));
      if (found.length > 1) throw new Error(`SKU ${skuId}: ambiguous option ${type}`);
      return found[0];
    };
    const stay = pick('303'), price = pick('302');
    if (!stay || !price) {
      if ([['303',stay],['302',price]].some(([type,value]) => !value && !options.some(o => String(o.optionType) === type))) {
        throw new Error(`SKU ${skuId}: missing structured stay or total`);
      }
      skip('option-not-active'); continue;
    }
    const match = /^(\d{1,3})天(\d{1,3})晚\s*·/u.exec(String(sku.skuName).normalize('NFKC'));
    if (!match || stay.optionValueUnit !== '晚' || Number(match[1]) !== Number(match[2]) + 1
        || String(stay.optionValue) !== match[2] || Number(match[2]) < 1) throw new Error(`SKU ${skuId}: invalid stay`);
    const policy = JSON.parse(stay.optionParam || '{}').travelPolicy;
    if (policy?.version !== 1 || !Number.isSafeInteger(policy.capacity) || policy.capacity < 1 || policy.capacity > 99
        || typeof policy.includedMeals !== 'string' || !policy.includedMeals.trim()) throw new Error(`SKU ${skuId}: invalid party or meals`);
    const namedParty = /·\s*(\d+)人$/u.exec(sku.skuName);
    if (namedParty && Number(namedParty[1]) !== policy.capacity) throw new Error(`SKU ${skuId}: mismatched party`);
    const today = civilToday(now);
    const { end, terms, notice } = termsOf(policy, today);
    if (end && end < today) { skip('stay-window-ended'); continue; }
    // 302 must be the transaction total. Never translate a person price to
    // a room price (or vice-versa) by multiplying or dividing the party.
    const unit = price.optionValueUnit;
    if (!(unit === '元/间' && /^(?:整间套餐总价|整段房价)$/u.test(price.optionName)
        || unit === '元/人' && /^(?:每人套餐总价|人均套餐总价)$/u.test(price.optionName))
        || decimal(price.optionValue) !== decimal(sku.price)) throw new Error(`SKU ${skuId}: unverified total or unit`);
    const meals = label(mealLabels.get(policy.includedMeals) ?? policy.includedMeals);
    const expiry = [sku, parent, stay, price].filter(x => x.invalidTime).map(x => timestamp(x.invalidTime));
    rows.push({ skuId: Number(skuId), ...roomLabel(parent.skuName), sourceRoom: parent.skuName, duration: `${match[1]}天${match[2]}晚`,
      party: `${policy.capacity}人`, meals, terms, notice, amount: decimal(price.optionValue), unit,
      stayEnd: end, expiresAt: expiry.length ? Math.min(...expiry) : null });
  }
  return { rows: rows.sort((a,b) => a.skuId - b.skuId), excluded };
}

const reviewedAliases = Object.freeze([
  { goodsId: 57, goodsTitle: '昆明五号基地（呈贡区斗南花市）', documentTitle: '昆明五号基地（斗南花市）' },
]);
export function buildQuotePlan(goods, documents, { now = new Date(), aliases = reviewedAliases } = {}) {
  const entries = Object.create(null), skipped = [], matches = [];
  const live = goods.filter(listed);
  const candidates = live.map(product => {
    const name = key(product.goodsName);
    const extra = aliases.filter(a => a.goodsId === product.goodsId && key(a.goodsTitle) === name)
      .map(a => key(a.documentTitle));
    const names = new Set([name, ...extra]);
    return documents.filter(d => names.has(key(d.title)));
  });
  const claims = new Map();
  for (const docs of candidates) for (const d of docs) claims.set(d.id, (claims.get(d.id) ?? 0) + 1);
  for (const [index, product] of live.entries()) {
    const summary = { goodsId: product.goodsId, goodsTitle: product.goodsName };
    const docs = candidates[index];
    if (docs.length !== 1 || claims.get(docs[0]?.id) !== 1 || !exactId.test(docs[0].id)) {
      skipped.push({ ...summary, reason: !docs.length ? 'unmatched' : docs.length > 1
        ? 'ambiguous-document' : 'ambiguous-product', candidates: docs.map(d => d.title) });
      continue;
    }
    const d = docs[0];
    const matched = { ...summary, id: d.id, title: d.title, match: key(d.title) === key(product.goodsName) ? 'exact' : 'reviewed-alias' };
    matches.push(matched);
    try {
      const { rows, excluded } = extractQuotes(product, now);
      if (!rows.length) { skipped.push({ ...matched, reason: 'no-active-quotes', excluded }); continue; }
      entries[d.id] = { title: d.title, goodsId: Number(product.goodsId), rows };
      matched.excluded = excluded;
    } catch (error) { skipped.push({ ...matched, reason: 'invalid-quote-data', detail: error.message }); }
  }
  return { entries, matches, skipped };
}

export function renderQuoteBlock(rows, now = new Date()) {
  const today = civilToday(now);
  const current = rows.filter(row => (!row.stayEnd || row.stayEnd >= today) && (row.expiresAt == null || row.expiresAt > +now));
  if (!current.length) return null;
  const groups = new Map();
  for (const row of current) {
    const meal = label(row.meals);
    const terms = [row.terms && label(row.terms), row.notice ? '须核上架条件' : ''].filter(Boolean).join('，');
    const cells = [label(row.room), label(row.duration), label(row.party), row.area ? label(row.area) : '', meal, terms, decimal(row.amount) + row.unit];
    if (!['元/间','元/人'].includes(row.unit) || !/^\d{1,3}天\d{1,3}晚$/u.test(row.duration)
        || !/^[1-9]\d?人$/u.test(row.party)) throw new Error('invalid stored quote');
    const mealHeading = recognizedMeals.test(meal) ? '餐标' : '餐标条件';
    const group = groups.get(mealHeading) ?? [];
    group.push('| ' + cells.join(' | ') + ' |');
    groups.set(mealHeading, group);
  }
  const tables = [...groups].map(([mealHeading, lines]) => [header.replace('餐标条件', mealHeading), ...new Set(lines)].join('\n'));
  return [START, '【官方已上架核实价目（同步自逸享荟）】', ...tables,
    '备注：表列为基础整段套餐报价；不另列押金、加价、儿童收费与参考均价。', END].join('\n');
}
function insertionOffset(text) {
  const m = frontmatter.exec(text);
  // Preserve a leading YAML metadata block; a later horizontal rule isn't YAML.
  return m?.index === 0 && m[0].endsWith('\n') ? m[0].length : text.startsWith('\uFEFF') ? 1 : 0;
}

export function mergeQuoteBlock(text, block) {
  const offset = insertionOffset(text);
  const tail = text.slice(offset);
  const end = tail.indexOf(END);
  let original = tail;
  if (tail.startsWith(START + '\n') && end > 0 && tail.slice(end + END.length).startsWith('\n\n')) {
    const beforeEnd = tail.slice(START.length, end);
    if (reserved.test(beforeEnd)) throw new Error('duplicate or malformed managed quote block');
    original = tail.slice(end + END.length + 2);
  }
  if (reserved.test(original)) throw new Error('duplicate or malformed managed quote block');
  if (block != null && (!block.startsWith(START + '\n') || !block.endsWith('\n' + END)
      || reserved.test(block.slice(START.length, -END.length)))) throw new Error('invalid managed quote block');
  return text.slice(0, offset) + (block == null ? '' : block + '\n\n') + original;
}

export function projectQuoteText(text, id, title, entries) {
  const quote = entries && Object.hasOwn(entries, id) && entries[id];
  // A renamed, retired or recreated source must not inherit stale memo data.
  if (quote?.title !== title) return text;
  if (reserved.test(text)) throw new Error('source contains reserved quote markers');
  return mergeQuoteBlock(text, renderQuoteBlock(quote.rows));
}

function validateState(entries) {
  if (!entries || typeof entries !== 'object' || Array.isArray(entries)) throw new Error('invalid quote state');
  for (const [id, value] of Object.entries(entries)) {
    if (!exactId.test(id) || !positiveId(value.goodsId) || typeof value.title !== 'string' || !value.title.trim()
        || !Array.isArray(value.rows) || !value.rows.length || value.rows.length > 1000
        || value.rows.some(row => !positiveId(row.skuId) || typeof row.notice !== 'string'
          || typeof row.terms !== 'string' || (row.expiresAt != null && !Number.isSafeInteger(row.expiresAt)))) {
      throw new Error('invalid stored quote document');
    }
    // Validate expired rows too; a malformed state never gets silently replaced.
    for (const row of value.rows) {
      if (row.stayEnd) date(row.stayEnd);
      renderQuoteBlock([{ ...row, stayEnd: '', expiresAt: null }]);
    }
  }
  return entries;
}

export async function readQuoteState(file) {
  let raw;
  try { raw = await readFile(file, 'utf8'); }
  catch (error) { if (error.code === 'ENOENT') return {}; throw error; }
  const stored = JSON.parse(raw);
  if (stored?.version !== 1) throw new Error('invalid quote state version');
  return validateState(stored.entries);
}

export async function withQuoteState(file, update, verify = async () => {}) {
  if (!isAbsolute(file)) throw new Error('quote state path must be absolute');
  const lockPath = file + '.lock';
  const lock = await open(lockPath, 'wx', 0o600).catch(error => {
    if (error.code === 'EEXIST') throw new Error('quote sync already running or needs lock recovery');
    throw error;
  });
  const nextPath = file + '.' + randomUUID() + '.next';
  try {
    const before = await readQuoteState(file);
    const after = validateState(await update(before));
    const changed = JSON.stringify(before) !== JSON.stringify(after);
    if (changed) {
      await writeFile(nextPath, JSON.stringify({ version: 1, entries: after }) + '\n', { flag: 'wx', mode: 0o600, flush: true });
      await rename(nextPath, file);
    }
    await verify();
    return changed;
  } finally {
    await unlink(nextPath).catch(error => { if (error.code !== 'ENOENT') throw error; })
      .finally(async () => { await lock.close(); await unlink(lockPath); });
  }
}

export function verifyQuoteReadback(payload, document, original, block) {
  if (payload.complete !== true || payload.document?.id !== document.id || payload.document.title !== document.title
      || payload.document.text !== mergeQuoteBlock(original, block)) throw new Error(`quote readback mismatch: ${document.title}`);
}

export const quoteDigest = block => block == null ? null : createHash('sha256').update(block).digest('hex');
