import assert from 'node:assert/strict';
import { test } from 'node:test';
import { createServer } from 'node:http';
import { mkdtemp, readFile, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { buildQuotePlan, extractQuotes, mergeQuoteBlock, renderQuoteBlock, readQuoteState, withQuoteState, verifyQuoteReadback } from './published-quotes.mjs';
import { createDirectoryHandler, selectedDocument } from './directory.mjs';

const now = new Date('2026-12-10T12:00:00Z');
const option = (optionType, optionValue, extra = {}) => ({
  goodsId: 32, skuId: 12, status: '1', optionType, optionValue, ...extra,
});
const fixture = () => ({
  goodsId: 32, goodsName: '昆明七号古滇基地', goodsType: 'hotel', status: '1', optionList: [
    { goodsId: 32, skuId: 11, status: '1', skuName: '85㎡两室一厅公寓｜A套餐（含餐费卡、休闲、温泉）', skuType: '200', parSkuId: '0' },
    { goodsId: 32, skuId: 12, status: '1', skuName: '16天15晚 · 含餐费卡储值权益；可按需刷卡用餐或自行做饭，非固定餐次 · 2人',
      skuType: '202', parSkuId: '11', price: 5200, options: [
        option('303', '15', { optionValueUnit: '晚', optionParam: JSON.stringify({
          travelPolicy: { version: 1, capacity: 2, includedMeals: '含餐费卡储值权益；可按需刷卡用餐或自行做饭，非固定餐次' },
        }) }),
        option('302', '5200.00', { optionName: '整间套餐总价', optionValueUnit: '元/间' }),
        option('301', '346.67', { optionValueUnit: '元/间/晚' }),
        option('304', '16天15晚 · 整间整段总价；押金500元；儿童另收费'),
      ],
    },
  ],
});
const doc = { id: 'doc32', title: '昆明七号古滇基地' };
const quotes = () => extractQuotes(fixture(), now).rows;
const block = () => renderQuoteBlock(quotes());

test('uses structured parent, stay, capacity and full package price, not averages or charges', () => {
  const rows = quotes();
  assert.equal(rows.length, 1);
  assert.deepEqual([rows[0].room, rows[0].duration, rows[0].party, rows[0].amount, rows[0].unit],
    ['两室一厅公寓', '16天15晚', '2人', '5200', '元/间']);
  assert.match(block(), /两室一厅公寓.*16天15晚.*2人.*85㎡.*餐卡非固定餐次.*5200元\/间/u);
  assert.doesNotMatch(block(), /346|500|做饭/u);
});

test('disabled parent, SKU or required option is never rendered', () => {
  for (const indexes of [[0], [1], [1, 0], [1, 1]]) {
    const goods = fixture();
    const [sku, opt] = indexes;
    (opt == null ? goods.optionList[sku] : goods.optionList[sku].options[opt]).status = '0';
    assert.equal(extractQuotes(goods, now).rows.length, 0);
  }
});

test('cross-goods options and mismatched price or nights fail closed', () => {
  for (const mut of [
    goods => { goods.optionList[1].options[0].goodsId = 33; },
    goods => { goods.optionList[1].options[1].optionValue = '2500'; },
    goods => { goods.optionList[1].options[0].optionValue = '14'; },
  ]) {
    const goods = fixture();
    mut(goods);
    assert.throws(() => extractQuotes(goods, now));
  }
});

test('retired SKU validity and expired stay range are excluded; future stay range is labelled', () => {
  const g = fixture();
  g.optionList[1].invalidTime = '2026-12-01 00:00:00';
  assert.equal(extractQuotes(g, now).rows.length, 0);
  delete g.optionList[1].invalidTime;
  const o = g.optionList[1].options[0];
  const { travelPolicy } = JSON.parse(o.optionParam);
  o.optionParam = JSON.stringify({ travelPolicy: {...travelPolicy, stayEnd: '2026-11-30'} });
  assert.equal(extractQuotes(g, now).rows.length, 0);
  o.optionParam = JSON.stringify({ travelPolicy: {...travelPolicy, stayStart: '2027-01-01', stayEnd: '2027-01-05'} });
  assert.match(renderQuoteBlock(extractQuotes(g, now).rows), /2027年1月1日至1月5日/u);
});

test('retains explicit check-in and eligibility restrictions without introducing surcharge prices', () => {
  const goods = fixture();
  const stay = goods.optionList[1].options[0];
  const { travelPolicy } = JSON.parse(stay.optionParam);
  travelPolicy.eligibilityNotice = '须2026-12-31前入住；春节期间不接待旅居客人；另有加价200元';
  stay.optionParam = JSON.stringify({ travelPolicy });
  const result = extractQuotes(goods, now).rows;
  assert.equal(result[0].notice, travelPolicy.eligibilityNotice);
  assert.match(renderQuoteBlock(result, now), /春节不适用，须2026年12月31日前入住，须核上架条件/u);
  assert.doesNotMatch(renderQuoteBlock(result, now), /200元(?!\/间)/u);
});

test('only exact normalized names or explicit two-sided aliases bind; fuzzy and duplicate rows are skipped', () => {
  const goods = fixture();
  const identical = { ...doc, title: ' 昆明 七号古滇基地 ' };
  assert.equal(buildQuotePlan([goods], [identical], { now }).entries.doc32.goodsId, 32);
  assert.equal(buildQuotePlan([goods], [{ ...doc, title: '昆明七号基地' }], { now }).skipped[0].reason, 'unmatched');
  assert.equal(buildQuotePlan([goods], [{ ...doc, title: '昆明七号基地' }], {
    now, aliases: [{ goodsId: 32, goodsTitle: goods.goodsName, documentTitle: '昆明七号基地' }],
  }).entries.doc32.goodsId, 32);
  assert.equal(buildQuotePlan([goods], [doc, { ...doc, id: 'wrong' }], { now }).skipped[0].reason, 'ambiguous-document');
  assert.equal(Object.keys(buildQuotePlan([goods, {...goods, goodsId: 88}], [doc], { now }).entries).length, 0);
});

test('prepend is idempotent, replacing/clearing preserves exact original bytes including CRLF and links', () => {
  const original = '\uFEFF---\r\nallowsCooking: true\r\n---\r\n原文\nhttps://example.com/media\n';
  const first = mergeQuoteBlock(original, block());
  assert.match(first, /^\uFEFF---\r\nallowsCooking: true\r\n---\r\n<!-- YXH_PUBLISHED_QUOTES_START -->/u);
  assert.equal(mergeQuoteBlock(first, block()), first);
  const replaced = mergeQuoteBlock(first, block().replace('5200','5250'));
  assert.doesNotMatch(replaced, /5200/u);
  assert.equal(mergeQuoteBlock(replaced, null), original);
  assert.throws(() => mergeQuoteBlock(original + '<!-- YXH_PUBLISHED_QUOTES_END -->', block()));
});

test('atomic state keeps prior entries and releases lock after failure; corrupt persisted data is not silently replaced', async t => {
  const root = await mkdtemp(join(tmpdir(), 'published-quotes-unit-'));
  t.after(() => rm(root, { recursive: true, force: true }));
  const file = join(root, 'quotes.json');
  const entry = { title: doc.title, goodsId: 32, rows: quotes() };
  await withQuoteState(file, state => ({ ...state, doc32: entry }));
  const before = await readFile(file, 'utf8');
  await assert.rejects(withQuoteState(file, async () => {
    await assert.rejects(withQuoteState(file, () => ({})), /already running/u);
    throw Error('preflight failed');
  }), /preflight failed/u);
  assert.equal(await readFile(file, 'utf8'), before);
  assert.equal(await withQuoteState(file, state => state), false);
  assert.deepEqual(await readQuoteState(file), { doc32: entry });
  await writeFile(file, 'broken');
  await assert.rejects(withQuoteState(file, () => ({})));
  assert.equal(await readFile(file, 'utf8'), 'broken');
});

test('exact reads merge only the same document ID and title, including after original refresh', async () => {
  const manifest = { documents: { doc32: { title: doc.title }, wrong: { title: doc.title } } };
  const state = { doc32: { title: doc.title, goodsId: 32, rows: quotes() } };
  for (const source of ['底稿', '下一周语雀正文']) {
    const { document } = await selectedDocument(manifest, doc.id, async () => source, state);
    assert.match(document.text, /5200元\/间/u);
    assert.ok(document.text.endsWith(source));
    assert.equal((await selectedDocument(manifest, 'wrong', async () => source, state)).document.text, source);
  }
  manifest.documents.doc32.title = '不同基地';
  assert.equal((await selectedDocument(manifest, doc.id, async () => '底稿', state)).document.text, '底稿');
});

test('readback rejects wrong document, lost original, wrong quote, and stale clearance', () => {
  const original = '原文';
  const complete = { complete: true, document: { ...doc, text: mergeQuoteBlock(original, block()) } };
  assert.doesNotThrow(() => verifyQuoteReadback(complete, doc, original, block()));
  for (const updates of [{ id: 'wrong' }, { title: 'wrong' }, { text: block() }, {text: original},
    {text: complete.document.text.replace('5200','5250')}]) {
    assert.throws(() => verifyQuoteReadback({ ...complete, document: { ...complete.document, ...updates } }, doc, original, block()));
  }
  assert.throws(() => verifyQuoteReadback(complete, doc, original, null));
});

test('automatic readback over real authenticated HTTP preserves original and isolated media in both publication orders', async t => {
  const root = await mkdtemp(join(tmpdir(), 'published-quotes-http-'));
  const file = join(root, 'quotes.json');
  const entry = { title: doc.title, goodsId: 32, rows: quotes() };
  let raw = '旧语雀正文，原飞书备份链接： https://example.test/docx/original';
  const media = { items:[{id:'media-owl', sourceId:'unchanged-id'}], total:1 };
  const handler = createDirectoryHandler({
    token:'unit-token', load: async () => ({ documents: { doc32:{ title:doc.title } } }),
    readDocument: async () => raw, loadQuotes: () => readQuoteState(file), loadMedia: async () => media,
  });
  const server = createServer(handler);
  await new Promise(resolve => server.listen(0,'127.0.0.1',resolve));
  t.after(async () => {
    await new Promise(resolve => server.close(resolve));
    await rm(root, { recursive:true, force:true });
  });
  const get = async query => {
    const response = await fetch(`http://127.0.0.1:${server.address().port}/documents?${query}`,
      { headers:{ authorization:'Bearer unit-token' } });
    assert.equal(response.status, 200);
    return response.json();
  };
  const check = async expected => {
    const response = await get('id=doc32');
    assert.equal(response.quoteProjection, 1);
    verifyQuoteReadback(response, doc, raw, expected);
    assert.deepEqual(await get('type=media'), media);
  };
  await check(null);
  await withQuoteState(file, () => ({ doc32:entry }), () => check(block()));
  raw += '\n本周语雀原文刷新；另一个视频链接 https://example.test/original.mp4';
  await check(block());
  await withQuoteState(file, () => ({}), () => check(null));
  // If the same real raw document/marker was malformed, fail without editing it.
  raw += '\n<!-- YXH_PUBLISHED_QUOTES_END -->';
  await assert.rejects(selectedDocument({documents:{doc32:{title:doc.title}}}, 'doc32',
    async () => raw, {doc32:entry}), /reserved quote markers/u);
});

test('bed dimensions are not consumed as occupancy and no new total is derived', () => {
  const g = fixture();
  g.optionList[0].skuName = '二居室1.8+1.5两人一间';
  const price = g.optionList[1].options[1];
  price.optionName = '每人套餐总价';
  price.optionValueUnit = '元/人';
  const [row] = extractQuotes(g, now).rows;
  assert.equal(row.room, '二居室1.8+1.5');
  assert.equal(row.amount + row.unit, '5200元/人');
});
