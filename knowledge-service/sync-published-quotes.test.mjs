import assert from 'node:assert/strict';
import { test } from 'node:test';
import { parseArgs, documentPages, makeUpdate, confirmRetirements } from './sync-published-quotes.mjs';

const plan = { entries: { D1: { goodsId: 1, title: '基地一' } }, matches: [{ id:'D1', goodsId:1 }], skipped: [] };

test('CLI requires one explicit mode and one exact selector', () => {
  for (const args of [[], ['--all'], ['--all','--dry-run','--apply'], ['--all','--goods-id','1','--dry-run'],
    ['--clear','--all','--apply'], ['--goods-id','1.5','--dry-run'], ['--title','--all','--dry-run']]) {
    assert.throws(() => parseArgs(args));
  }
  assert.deepEqual(parseArgs(['--dry-run','--goods-id','32']), { mode:'dry-run', selector:'goods-id', value:'32', clear:false });
});

test('catalog pagination cannot accept duplicates, mixed snapshots or an incomplete directory', async () => {
  const item = id => ({ id, title: id, sourceId: id, sourceType:'feishu_docx' });
  const first = { items:[item('D1')],total:2,snapshot:'revision',nextCursor:'next' };
  const next = { items:[item('D2')],total:2,snapshot:'revision',nextCursor:null };
  assert.deepEqual(await documentPages(async cursor => cursor ? next : first), [item('D1'), item('D2')]);
  for (const page of [{...next, items:[]}, {...next, items:[item('D1')]}, {...next, snapshot:'new'}]) {
    await assert.rejects(documentPages(async cursor => cursor ? page : first));
  }
});

test('partial refresh cannot change an unrelated entry; full refresh clears only confidently retired quote entries', () => {
  const prior = { D1: { goodsId:1 }, D2:{ goodsId:2 }, D3:{ goodsId:3 } };
  assert.deepEqual({...makeUpdate(prior,plan,[{goodsId:1},{goodsId:2}],false)}, { ...prior, ...plan.entries });
  assert.deepEqual({...makeUpdate(prior,plan,[{goodsId:1},{goodsId:2}],true, new Set([3]))}, {
    D1: plan.entries.D1, D2: prior.D2,
  });
  assert.throws(() => makeUpdate({D1:{goodsId:2}},plan,[{goodsId:1}],true), /reassign/u);
});

test('absence from the full list is not proof of retirement by itself', async () => {
  const before = { D1:{ goodsId:1 }, D2:{ goodsId:2 }, D3:{ goodsId:3 } };
  const calls = [];
  const result = await confirmRetirements(before, [{goodsId:1}], async id => {
    calls.push(id);
    return { code:200, data:id === 2 ? { goodsId:2, goodsType:'hotel', status:'0' } : null };
  });
  assert.deepEqual(result, new Set([2, 3]));
  assert.deepEqual(calls, [2, 3]);
  for (const payload of [{code:200}, {code:200, data:{goodsId:2, goodsType:'hotel', status:'1'}},
    {code:200, data:{goodsId:3, goodsType:'hotel', status:'0'}}, {code:503}, {code:200, data:{goodsId:2}}]) {
    await assert.rejects(confirmRetirements({ D2:before.D2 }, [{goodsId:1}], async () => payload), /retirement/u);
  }
  assert.deepEqual({...makeUpdate(before,plan,[{goodsId:1}],true)}, { ...before, ...plan.entries });
});
