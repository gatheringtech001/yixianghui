import { pathToFileURL } from 'node:url';
import { setTimeout as delay } from 'node:timers/promises';
import { DEFAULT_QUOTE_STATE, buildQuotePlan, mergeQuoteBlock, renderQuoteBlock, quoteDigest,
  verifyQuoteReadback, withQuoteState } from './published-quotes.mjs';

const catalogUrl = 'https://shzxj.lk01.cn/api/mnp/index';
const kbUrl = 'https://gatheringtech.com/knowledge/documents';
const usage = 'Usage: node sync-published-quotes.mjs (--dry-run|--apply) (--all|--goods-id ID|--title TITLE) [--clear (single only)]';
const nameKey = text => text.normalize('NFKC').replace(/\p{White_Space}+/gu, '');

export function parseArgs(args) {
  let mode, selector, value, clear = false;
  for (let i = 0; i < args.length; i++) {
    const arg = args[i];
    if (['--dry-run','--apply'].includes(arg) && !mode) mode = arg.slice(2);
    else if (arg === '--clear' && !clear) clear = true;
    else if (['--all','--goods-id','--title'].includes(arg) && !selector) {
      selector = arg.slice(2);
      if (selector !== 'all') {
        value = args[++i];
        if (!value?.trim() || value.startsWith('--') || selector === 'goods-id' && !/^[1-9]\d{0,14}$/u.test(value)) {
          throw new Error(usage);
        }
      }
    } else throw new Error(usage);
  }
  if (!mode || !selector || (clear && (mode !== 'apply' || selector === 'all'))) throw new Error(usage);
  return { mode, selector, value, clear };
}

async function get(url, token) {
  const endpoint = new URL(url);
  const sourceId = endpoint.searchParams.get('id');
  for (let attempt = 0;; attempt += 1) {
    let response;
    try {
      response = await fetch(url, { method: 'GET', redirect: 'error', signal: AbortSignal.timeout(35_000),
        headers: { 'cache-control': 'no-cache', ...(token && { authorization: 'Bearer ' + token }) } });
    } catch (error) {
      if (error.name !== 'TimeoutError' || attempt >= 3) throw error;
    }
    if (response?.ok) return response.json();
    if (response && (!([429, 502, 503, 504].includes(response.status)) || attempt >= 3)) {
      throw new Error(`GET ${endpoint.pathname}${sourceId ? ' id=' + sourceId : ''}: HTTP ${response.status}`);
    }
    const backoff = Number(response?.headers.get('retry-after'));
    await response?.body?.cancel();
    await delay(Math.min(10_000, Math.max(1_250 * 2 ** attempt, (backoff || 0) * 1000)));
  }
}

export async function documentPages(page) {
  const byId = new Map(), cursors = new Set();
  let cursor, total, snapshot;
  do {
    const result = await page(cursor);
    if (!Array.isArray(result.items) || !Number.isSafeInteger(result.total) || result.total < 1
        || typeof result.snapshot !== 'string' || !result.snapshot
        || (total != null && (result.total !== total || result.snapshot !== snapshot))) {
      throw new Error('invalid or changing document directory');
    }
    total = result.total; snapshot = result.snapshot;
    for (const item of result.items) {
      if (typeof item.title !== 'string' || !item.title.trim() || !/^[A-Za-z0-9_-]{1,256}$/u.test(item.id)
          || item.id !== item.sourceId || item.sourceType !== 'feishu_docx' || byId.has(item.id)) {
        throw new Error('invalid or duplicate document identity');
      }
      byId.set(item.id, item);
    }
    cursor = result.nextCursor;
    if (cursor != null && (typeof cursor !== 'string' || !cursor || cursors.has(cursor) || !result.items.length
        || byId.size >= total)) throw new Error('document pagination stalled');
    cursors.add(cursor);
  } while (cursor);
  if (byId.size !== total) throw new Error('incomplete document directory');
  return [...byId.values()];
}

function catalogRows(payload) {
  const rows = payload.data;
  if (payload.code !== 200 || !Array.isArray(rows) || !rows.length
      || rows.some(g => !Number.isSafeInteger(g.goodsId) || g.goodsId < 1 || typeof g.goodsName !== 'string'
        || !g.goodsName.trim() || g.goodsType !== 'hotel' || !['1', 1].includes(g.status))
      || new Set(rows.map(g => g.goodsId)).size !== rows.length) throw new Error('invalid/empty published hotel catalog');
  return rows;
}

async function mapBounded(rows, action, parallel = 4) {
  const output = [];
  for (let i = 0; i < rows.length; i += parallel) {
    // Wait for the entire batch to settle before releasing an apply lock.
    const batch = await Promise.allSettled(rows.slice(i, i + parallel).map(action));
    const failed = batch.find(item => item.status === 'rejected');
    if (failed) throw failed.reason;
    output.push(...batch.map(item => item.value));
  }
  return output;
}

export async function confirmRetirements(before, rows, loadDetail) {
  const published = new Set(rows.map(row => row.goodsId));
  const missing = [...new Set(Object.values(before).map(entry => entry.goodsId))].filter(id => !published.has(id));
  return new Set(await mapBounded(missing, async id => {
    const detail = await loadDetail(id);
    const goods = detail?.data;
    if (detail?.code !== 200 || !(goods === null || (
      goods?.goodsId === id && (['0', 0].includes(goods.status)
        || ['1', 1].includes(goods.status) && typeof goods.goodsType === 'string'
          && goods.goodsType.trim() && goods.goodsType !== 'hotel')
    ))) throw new Error(`cannot confirm hotel retirement: goodsId=${id}`);
    return id;
  }));
}

export function makeUpdate(before, plan, rows, all, retired = new Set()) {
  const after = Object.assign(Object.create(null), before);
  const published = new Set(rows.map(row => row.goodsId));
  if (all) {
    for (const [id, prior] of Object.entries(before)) {
      if (!published.has(prior.goodsId) && retired.has(prior.goodsId)) delete after[id];
    }
  }
  for (const [id, next] of Object.entries(plan.entries)) {
    if (before[id] && before[id].goodsId !== next.goodsId) throw new Error('refusing to reassign a managed document');
    for (const [oldId, old] of Object.entries(before)) {
      if (oldId !== id && old.goodsId === next.goodsId) {
        // A directory replacement may give the exact title a new ID.
        // Do not leave the old association readable if that ID reappears.
        delete after[oldId];
      }
    }
    after[id] = next;
  }
  for (const skip of plan.skipped.filter(item => item.reason === 'no-active-quotes')) {
    if (before[skip.id]?.goodsId === skip.goodsId) delete after[skip.id];
  }
  return after;
}

async function run(args, env = process.env) {
  const token = env.KNOWLEDGE_API_TOKEN?.trim();
  if (!token) throw new Error('KNOWLEDGE_API_TOKEN is required for authenticated readback');
  const stateFile = env.KNOWLEDGE_QUOTE_STATE_FILE || DEFAULT_QUOTE_STATE;
  const loadDocs = () => documentPages(cursor => {
    const query = new URLSearchParams({ type:'document', limit:'200', ...(cursor && { cursor }) });
    return get(kbUrl + '?' + query, token);
  });
  const loadCatalog = async () => catalogRows(await get(catalogUrl + '/get_goods_list?goodsType=hotel'));
  const loadDetail = id => get(catalogUrl + '/get_goods_info/' + id);
  const read = async doc => {
    const result = await get(kbUrl + '?id=' + encodeURIComponent(doc.id), token);
    if (result.complete !== true || result.document?.id !== doc.id || result.document.sourceId !== doc.id
        || result.document.title !== doc.title || result.document.sourceUrl !== doc.sourceUrl
        || typeof result.document.text !== 'string' || !result.document.text.trim()) {
      throw new Error(`incomplete or mismatched document: ${doc.title}`);
    }
    return result;
  };
  const titleIsSelected = title => typeof title === 'string' && nameKey(title) === nameKey(args.value);
  let report, verify = [];
  const planChange = async (before) => {
    const now = new Date();
    const docs = await loadDocs();
    const byId = new Map(docs.map(doc => [doc.id, doc]));
    let after, picked, catalogSize, didSkipTarget = false;
    if (args.clear) {
      const found = Object.entries(before).filter(([, entry]) => args.selector === 'goods-id'
        ? String(entry.goodsId) === args.value : titleIsSelected(entry.title));
      if (found.length !== 1 || byId.get(found[0][0])?.title !== found[0][1].title) {
        throw new Error('clear needs exactly one currently bound managed document');
      }
      after = Object.assign(Object.create(null), before);
      delete after[found[0][0]];
      picked = { matches:[], skipped:[], entries:{} };
    } else {
      const catalog = await loadCatalog();
      catalogSize = catalog.length;
      const stillSameCatalog = async () => {
        const current = await loadCatalog();
        const factList = rows => JSON.stringify(rows.map(row => [row.goodsId, row.goodsName]).sort((a,b) => a[0]-b[0]));
        if (factList(catalog) !== factList(current)) throw new Error('hotel list changed during refresh; retry');
      };
      const matchesTitle = (product, match) => titleIsSelected(product.goodsName) || titleIsSelected(match?.title);
      // Use the full list for claims so --goods-id cannot bypass a duplicate
      // document/product match elsewhere in the same published catalogue.
      const candidatePlan = buildQuotePlan(catalog, docs, { now });
      const candidates = catalog.filter(product => args.selector === 'all'
        || args.selector === 'goods-id' && String(product.goodsId) === args.value
        || args.selector === 'title' && matchesTitle(product, candidatePlan.matches.find(m => m.goodsId === product.goodsId)));
      if (args.selector !== 'all' && candidates.length !== 1) throw new Error('selector did not identify exactly one published hotel');
      const details = await mapBounded(candidates, async product => {
        const payload = await loadDetail(product.goodsId);
        const detail = payload.data;
        if (payload.code !== 200 || detail?.goodsId !== product.goodsId || detail.goodsName !== product.goodsName
            || detail.goodsType !== 'hotel' || !['1', 1].includes(detail.status) || !Array.isArray(detail.optionList)) {
          throw new Error(`changed or invalid hotel detail: goodsId=${product.goodsId}`);
        }
        return detail;
      });
      picked = buildQuotePlan(catalog.map(product => details.find(d => d.goodsId === product.goodsId) ?? product), docs, { now });
      const goodsIds = new Set(candidates.map(product => product.goodsId));
      picked.matches = picked.matches.filter(item => goodsIds.has(item.goodsId));
      picked.skipped = picked.skipped.filter(item => goodsIds.has(item.goodsId));
      picked.entries = Object.fromEntries(Object.entries(picked.entries).filter(([, entry]) => goodsIds.has(entry.goodsId)));
      didSkipTarget = args.selector !== 'all' && !Object.keys(picked.entries).length
        && picked.skipped.some(item => item.reason !== 'no-active-quotes');
      const retired = args.mode === 'apply' && args.selector === 'all'
        ? await confirmRetirements(before, catalog, loadDetail) : new Set();
      if (args.mode === 'apply') await stillSameCatalog();
      after = makeUpdate(before, picked, catalog, args.selector === 'all', retired);
    }
    const candidateIds = new Set([...Object.keys(picked.entries), ...Object.keys(before).filter(id => !after[id])]);
    const visibleIds = [...candidateIds].filter(id => byId.has(id));
    report = { mode: args.mode, catalogSize, documentCount:docs.length, matched:picked.matches, skipped:picked.skipped,
      managed: Object.entries(picked.entries).map(([id, entry]) => ({ id, title: entry.title, goodsId: entry.goodsId,
        skuCount:entry.rows.length, quoteHash:quoteDigest(renderQuoteBlock(entry.rows, now)),
        ...(args.mode === 'dry-run' && { block:renderQuoteBlock(entry.rows, now) }) })),
      cleared: [...candidateIds].filter(id => !after[id]), didSkipTarget };
    if (args.mode === 'apply') {
      const unsafe = picked.skipped.filter(item => !['unmatched','no-active-quotes'].includes(item.reason)
        || item.reason === 'unmatched' && Object.values(before).some(entry => entry.goodsId === item.goodsId));
      if (didSkipTarget || unsafe.length) {
        console.log(JSON.stringify(report));
        throw new Error('held apply due to an unmatched target or ambiguous/invalid quote data');
      }
      if (!visibleIds.length) throw new Error('no visible managed documents to verify');
      verify = await mapBounded(visibleIds, async id => {
        const doc = byId.get(id), old = before[id], next = after[id];
        const response = await read(doc);
        if (response.quoteProjection !== 1) throw new Error('quote projection not installed on online service');
        const original = mergeQuoteBlock(response.document.text, null);
        verifyQuoteReadback(response, doc, original, old?.title === doc.title ? renderQuoteBlock(old.rows, now) : null);
        return { doc, original, block: next?.title === doc.title ? renderQuoteBlock(next.rows, now) : null };
      });
      // Refuse if the exact catalog identity changes while reading bodies.
      const latest = new Map((await loadDocs()).map(doc => [doc.id, doc]));
      if (visibleIds.some(id => latest.get(id)?.title !== byId.get(id).title
        || latest.get(id)?.sourceUrl !== byId.get(id).sourceUrl)) throw new Error('document identity changed; retry');
    } else {
      await mapBounded(visibleIds, async id => {
        const doc = byId.get(id), response = await read(doc);
        mergeQuoteBlock(response.document.text, renderQuoteBlock(after[id].rows, now));
      });
    }
    return after;
  };

  if (args.mode === 'dry-run') await planChange({});
  else {
    const changed = await withQuoteState(stateFile, planChange, async () => {
      try {
        await mapBounded(verify, async ({ doc, original, block }) => verifyQuoteReadback(await read(doc), doc, original, block));
      } catch (error) {
        throw new Error(`state may be committed but GET readback failed: ${error.message}; inspect before retry or rollback`);
      }
    });
    report.changed = changed;
    report.verified = verify.length;
  }
  console.log(JSON.stringify(report, null, 2));
  return report.didSkipTarget ? 1 : 0;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  if (process.argv.length === 3 && process.argv[2] === '--help') console.log(usage);
  else try { process.exitCode = await run(parseArgs(process.argv.slice(2))); }
  catch (error) { console.error(error.message); process.exitCode = 1; }
}
