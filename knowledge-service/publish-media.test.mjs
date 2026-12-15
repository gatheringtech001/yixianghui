import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import zlib from 'node:zlib';
import { formatMediaPublicationReceipt } from './media-sync.mjs';
import { publishMedia, publicationBatches, publicationResult, publishSnapshot, refreshDocuments, retireDocumentMedia } from './publish-media.mjs';

test('deleted-document media retirement uses an isolated scope and never replaces or republishes the media generation', async () => {
  let script, snapshot;
  const result = await retireDocumentMedia(['removed-article'], async value => {
    snapshot = value;
    const publicationHash = crypto.createHash('sha256').update(JSON.stringify(value)).digest('hex');
    return publishSnapshot(value, { wait: async () => {}, command: (args, input) => {
      if (args.includes('put')) { script = JSON.parse(input).properties.source.script; return ''; }
      return JSON.stringify({ properties: { instanceView: { executionState: 'Succeeded', exitCode: 0,
        output: script ? JSON.stringify({ documentMediaRetirementComplete: true, checkedPoints: 2, removedRecords: 2, publicationHash }) : '' } } });
    } });
  });
  assert.equal(result.removedRecords, 2);
  assert.deepEqual(snapshot.records, []);
  assert.equal(snapshot.partial, true);
  assert.equal(snapshot.refreshText, false);
  assert.equal(snapshot.replacement, undefined);
  assert.match(script, /if \(true\) process\.exit\(0\)/);
  assert.ok(script.includes("point.payload?.source_id !== points.get(point.id)"));
  assert.ok(script.includes("slugs.has(slug) && ['image','video'].includes(kind)"));
  await assert.rejects(retireDocumentMedia(['feishu:foreign'], () => assert.fail()), /Invalid/);
  await assert.rejects(retireDocumentMedia(['removed-article'], async () => ({ removedRecords: 2 })), /receipt/);
});

test('post-retirement text refresh neither overwrites nor republishes media snapshot', async () => {
  let script;
  const snapshot = { version: 1, records: [], textOnly: true, expectedDocuments: [{ token: 'new', title: 'current' }] };
  const hash = crypto.createHash('sha256').update(JSON.stringify(snapshot)).digest('hex');
  await publishSnapshot(snapshot, { wait: async () => {}, command: (args, input) => {
    if (args.includes('put')) { script = JSON.parse(input).properties.source.script; return ''; }
    return JSON.stringify({ properties: { instanceView: { executionState: 'Succeeded', exitCode: 0,
      output: script ? JSON.stringify({ textReconciliationComplete: true, publicationHash: hash }) : '' } } });
  } });
  assert.ok(script.indexOf('if (true) process.exit(0)') < script.indexOf('fs.writeFileSync'));
  assert.ok(script.indexOf("/admin/sync") < script.indexOf('textReconciliationComplete:true'));
  assert.match(script, /TEXT_RECEIPT\nexit 0\nfi\nnode --env-file/);
  let published;
  await refreshDocuments([{ token: 'new', title: 'current' }], async value => {
    published = value; return { textReconciliationComplete: true };
  });
  const { requestId, ...intent } = published;
  assert.deepEqual(intent, snapshot);
  assert.match(requestId, /^[a-f0-9-]{36}$/);
  await refreshDocuments([{ token: 'new', title: 'current' }], async value => {
    assert.notEqual(value.requestId, requestId);
    return { textReconciliationComplete: true };
  });
  await assert.rejects(refreshDocuments([], () => assert.fail()), /Invalid/);
  await assert.rejects(refreshDocuments([{ token: 'new', title: 'current' }], async () => ({})), /Missing/);
});

test('cold work is bounded but warm records are not needlessly split into many ARM jobs', () => {
  const records = Array.from({ length: 300 }, (_, i) => ({ id: 'image:' + i, media: { kind: 'image' } }));
  const snapshot = { version: 1, records };
  const cold = publicationBatches(snapshot);
  assert.equal(cold.length, 3); assert.ok(cold.every(batch => batch.length <= 128));
  assert.equal(publicationBatches(snapshot, new Set(records.map(row => row.id))).length, 1);
  const videos = Array.from({ length: 20 }, (_, i) => ({ id: 'video:' + i,
    media: { kind: 'video', fileToken: 'file' + Math.floor(i / 2), startSeconds: (i % 2) * 30, endSeconds: (i % 2 + 1) * 30 } }));
  const batches = publicationBatches({ version: 1, records: videos });
  for (const batch of batches) {
    assert.ok(batch.length <= 8);
    for (const row of batch) assert.equal(batch.filter(sibling => sibling.media.fileToken === row.media.fileToken).length, 2);
  }
  assert.deepEqual(batches.flat(), videos);
});

test('only complete authoritative video batches enable cache release', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'video-publication-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const file = path.join(root, 'snapshot.json');
  const records = [0, 1].map(startSeconds => ({ id: 'video:' + startSeconds,
    media: { kind: 'video', fileToken: 'same-file', startSeconds, endSeconds: startSeconds + 1 } }));
  for (const replacement of [true, false]) {
    await fs.writeFile(file, JSON.stringify({ version: 1, replacement, records, partial: !replacement }));
    const calls = [];
    await publishMedia(file, async value => { calls.push(value); return { replacement: value.replacement, failures: 0 }; });
    const batches = calls.filter(value => !value.replacement);
    assert.equal(batches.length, 1);
    assert.deepEqual(batches[0].records, records);
    assert.equal(batches[0].releaseVerifiedVideoSources, replacement);
    assert.ok(calls.filter(value => value.replacement).every(value => !value.releaseVerifiedVideoSources));
  }
});

test('ARM success must carry this exact batch hash, not the preceding command receipt', async () => {
  const snapshot = { version: 1, records: [] };
  const hash = crypto.createHash('sha256').update(JSON.stringify(snapshot)).digest('hex');
  let puts = 0, polls = 0;
  const command = args => {
    if (args.includes('put')) { puts++; return ''; }
    const view = !puts ? { executionState: 'Succeeded', exitCode: 0 }
      : ++polls === 1 ? { executionState: 'Succeeded', exitCode: 0, output: JSON.stringify({ publicationHash: 'f'.repeat(64) }) }
        : { executionState: 'Succeeded', exitCode: 0, output: JSON.stringify({ publicationHash: hash, records: 0 }) };
    return JSON.stringify({ properties: { instanceView: view } });
  };
  const result = await publishSnapshot(snapshot, { command, wait: async () => {}, attempts: 3 });
  assert.equal(result.publicationHash, hash); assert.equal(polls, 2); assert.equal(puts, 1);
});

test('active remote publication is never overwritten by another PUT', async () => {
  await assert.rejects(publishSnapshot({ version: 1, records: [] }, {
    command: args => { assert.ok(!args.includes('put')); return JSON.stringify({ properties: { instanceView: { executionState: 'Running' } } }); },
    wait: async () => {},
  }), /already running/);
});

test('remote failures expose exit/cause without credential-bearing URLs', async () => {
  let submitted = false;
  await assert.rejects(publishSnapshot({ version: 1, records: [] }, {
    command: args => {
      if (args.includes('put')) { submitted = true; return ''; }
      return JSON.stringify({ properties: { instanceView: submitted
        ? { executionState: 'Failed', startTime: new Date().toISOString(), exitCode: -1,
          error: 'Timeout: signal: killed api-key=fixture-secret https://private.test/?token=hidden' }
        : { executionState: 'Succeeded', exitCode: 0 } } });
    }, wait: async () => {},
  }), error => /Timeout: signal: killed/.test(error.message) && /exit=-1/.test(error.message)
    && !/fixture-secret|private.test|hidden/.test(error.message));
});

test('transient status GET failures poll the accepted job instead of resubmitting it', async () => {
  const snapshot = { version: 1, records: [] };
  const hash = crypto.createHash('sha256').update(JSON.stringify(snapshot)).digest('hex');
  let puts = 0, polls = 0;
  await publishSnapshot(snapshot, { wait: async () => {}, attempts: 4, command: args => {
    if (args.includes('put')) { puts++; return ''; }
    if (puts && ++polls < 3) throw new Error('ARM read timeout');
    return JSON.stringify({ properties: { instanceView: { executionState: 'Succeeded', exitCode: 0,
      output: puts ? JSON.stringify({ publicationHash: hash }) : '' } } });
  } });
  assert.equal(puts, 1); assert.equal(polls, 3);
});

test('ambiguous transient PUT failure reads back the new hash without replaying the write', async () => {
  const snapshot = { version: 1, records: [] };
  const publicationHash = crypto.createHash('sha256').update(JSON.stringify(snapshot)).digest('hex');
  const old = new Date(Date.now() - 1000).toISOString();
  const current = new Date().toISOString();
  for (const accepted of [true, false]) {
    let puts = 0, polls = 0, initial = 0;
    const operation = publishSnapshot(snapshot, { wait: async () => {}, attempts: 8, command: args => {
      if (args.includes('put')) { puts++; throw new Error('ARM transport failed: URLError'); }
      if (!puts && ++initial === 1) throw new Error('ARM transport failed: TimeoutError');
      const startTime = puts && ++polls >= 2 && accepted ? current : old;
      return JSON.stringify({ properties: { instanceView: { executionState: 'Succeeded', exitCode: 0, startTime,
        output: JSON.stringify({ publicationHash }) } } });
    } });
    if (accepted) assert.equal((await operation).publicationHash, publicationHash);
    else await assert.rejects(operation, /URLError/);
    assert.equal(puts, 1);
    assert.equal(polls, accepted ? 2 : 6);
  }
});

test('full multi-batch publication finalizes only after every batch succeeds', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'media-publication-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const file = path.join(root, 'snapshot.json');
  const records = Array.from({ length: 4 }, (_, id) => ({ id: 'image:' + id, text: crypto.randomBytes(300_000).toString('base64') }));
  await fs.writeFile(file, JSON.stringify({ version: 1, replacement: true, records, failures: [] }));
  const calls = [];
  await publishMedia(file, async batch => calls.push(batch));
  assert.ok(calls.length > 2);
  assert.ok(calls.slice(0, -1).every(batch => batch.partial && !batch.replacement));
  assert.equal(calls[0].refreshText, true);
  assert.ok(calls.slice(1).every(batch => !batch.refreshText));
  const final = calls.at(-1);
  assert.equal(final.replacement, true); assert.equal(final.partial, false);
  assert.deepEqual(final.records, []);
  assert.deepEqual(final.replacementRecords.map(row => row.id), records.map(row => row.id));
  let attempts = 0;
  await assert.rejects(publishMedia(file, async () => { if (++attempts === 2) throw new Error('transport failed'); }), /transport failed/);
  assert.equal(attempts, 2);
  attempts = 0;
  await assert.rejects(publishMedia(file, async batch => {
    assert.equal(batch.partial, true);
    return { failures: ++attempts === 1 ? 1 : 0 };
  }), /1 record\(s\) pending retry/);
  assert.equal(attempts, calls.length - 1);
  await fs.writeFile(file, JSON.stringify({ version: 1, replacement: true, partial: true, records }));
  await assert.rejects(publishMedia(file, () => assert.fail('must not publish incomplete data')), /incomplete/);
});

test('partial publication carries exact retired source IDs across batches', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'media-partial-retirements-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const file = path.join(root, 'snapshot.json');
  const records = Array.from({ length: 129 }, (_, i) => ({ id: 'image:' + i, media: { kind: 'image' } }));
  await fs.writeFile(file, JSON.stringify({ version: 1, partial: true, replacement: false, records }));
  const result = await publishMedia(file, async batch => ({
    failures: 0, retiredRecords: 1, retiredSourceIds: ['media:' + batch.records[0].id],
  }));
  assert.equal(result.finalized, false);
  assert.deepEqual(result.retiredSourceIds, ['media:image:0', 'media:image:128']);
  await assert.rejects(publishMedia(file, async () => ({
    failures: 0, retiredRecords: 1, retiredSourceIds: ['media:image:128'],
  })), /Invalid batch retirement receipt/);
  await assert.rejects(publishMedia(file, async () => ({
    failures: 0, retiredRecords: 1,
  })), /Invalid batch retirement receipt/);
});

test('warm batch receipt retains exact exclusions within Azure stdout limit', () => {
  const hash = 'a'.repeat(64);
  const bitmap = Buffer.alloc(Math.ceil(13933 / 8));
  bitmap[1741] = 16; // Last submitted record.
  const receipt = { records: 13913, indexedPoints: 0, changedRecords: 0, payloadUpdates: 0,
    retiredRecords: 20, removedRecords: 0, replacement: false, missingCandidates: 0,
    failures: 0, failedRecords: [], failureDetails: [],
    retiredSourceIds: Array.from({ length: 20 }, (_, i) => `media:yuque:image:${crypto.createHash('sha256').update(String(i)).digest('hex')}:${i}`),
    policyBlocked: 1, policyBits: bitmap.toString('base64'), publicationHash: hash };
  const legacy = formatMediaPublicationReceipt(receipt);
  assert.ok(Buffer.byteLength(legacy + '\n') > 4096);
  const compact = formatMediaPublicationReceipt(receipt, true);
  assert.ok(Buffer.byteLength(compact + '\n') <= 4096, 'stdout would truncate the current receipt');
  assert.deepEqual(publicationResult({ output: compact }, hash), receipt);
  assert.deepEqual(publicationResult({ output: legacy }, hash), receipt);
  assert.equal(publicationResult({ output: compact }, 'b'.repeat(64)), null);
  assert.equal(publicationResult({ output: compact.slice(0, -8) }, hash), null);
  const oversized = { publicationHash: hash, padding: 'x'.repeat(1024 * 1024) };
  const packed = zlib.deflateRawSync(JSON.stringify(oversized)).toString('base64');
  assert.equal(publicationResult({ output: JSON.stringify({ compressedMediaReceipt: packed }) }, hash), null);
  assert.deepEqual(JSON.parse(formatMediaPublicationReceipt(oversized, true)),
    { publicationHash: hash, mediaReceiptTooLarge: true });
});

test('partial publication carries each batch policy exclusion without treating a count as an identity', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'media-partial-policy-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const file = path.join(root, 'snapshot.json');
  const records = Array.from({ length: 129 }, (_, i) => ({ id: 'image:' + i, media: { kind: 'image' } }));
  await fs.writeFile(file, JSON.stringify({ version: 1, partial: true, replacement: false, records }));
  const publish = (receipt = {}) => publishMedia(file, async ({ records: batch }) => {
    const policy = Buffer.alloc(Math.ceil(batch.length / 8));
    policy[0] = batch.length > 1 ? 2 : 1;
    return { failures: 0, retiredSourceIds: batch.length > 1 ? ['media:image:0'] : [],
      policyBlocked: 1, policyBits: policy.toString('base64'), ...receipt };
  });
  const result = await publish();
  assert.equal(result.finalized, false);
  assert.deepEqual(result.retiredSourceIds, ['media:image:0', 'media:image:1', 'media:image:128']);
  assert.deepEqual(result.policyBlockedSourceIds, ['media:image:1', 'media:image:128']);
  await assert.rejects(publish({ policyBits: undefined }), /Invalid media policy exclusion bitmap/);
  await assert.rejects(publish({ policyBits: 'Ag==!' }), /Invalid media policy exclusion bitmap/);
  const tail = Buffer.alloc(16);
  tail[0] = 2;
  await assert.rejects(publishMedia(file, async ({ records: batch }) => ({ failures: 0,
    policyBlocked: 1, policyBits: batch.length > 1 ? tail.toString('base64') : 'Ag==' })), /Invalid media policy exclusion bitmap/);
  await assert.rejects(publish({ policyBlocked: 2 }), /Media policy exclusion count mismatch/);
  const overlap = Buffer.alloc(16);
  overlap[0] = 1;
  await assert.rejects(publish({ policyBits: overlap.toString('base64') }), /Ineligible media/);
});

test('only the matching failed ingestion receipt lets processing proceed', async () => {
  const snapshot = { version: 1, records: [{ id: 'a' }], partial: true };
  const hash = crypto.createHash('sha256').update(JSON.stringify(snapshot)).digest('hex');
  for (const match of [true, false]) {
    let submitted = false;
    const operation = publishSnapshot(snapshot, { wait: async () => {}, command: args => {
      if (args.includes('put')) { submitted = true; return ''; }
      return JSON.stringify({ properties: { instanceView: submitted
        ? { executionState: 'Failed', exitCode: 1, startTime: new Date().toISOString(),
          output: JSON.stringify({ publicationHash: match ? hash : 'old', failures: 1 }) }
        : { executionState: 'Succeeded', exitCode: 0 } } });
    } });
    if (match) assert.equal((await operation).failures, 1);
    else await assert.rejects(operation, /Media publish failed/);
  }
});

test('final receipt binds policy exclusions to exact image or Feishu video identities', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'media-policy-receipt-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const file = path.join(root, 'snapshot.json');
  const rows = ['image', 'image', 'pdf', 'video', 'video'].map((kind, i) => ({
    id: kind + ':' + i, media: { kind, ...(i === 4 ? { sourceMode: 'yuque_article' } : {}), startSeconds: 0, endSeconds: 1 },
  }));
  await fs.writeFile(file, JSON.stringify({ version: 1, replacement: true, records: rows }));
  const publish = bits => publishMedia(file, async batch => batch.replacement
    ? { replacement: true, policyBlocked: 1, policyBits: bits, retiredSourceIds: ['media:image:0'] }
    : { failures: 0 });
  const result = await publish('Ag==');
  assert.equal(result.finalized, true);
  assert.deepEqual(result.retiredSourceIds, ['media:image:0', 'media:image:1']);
  assert.deepEqual(result.policyBlockedSourceIds, ['media:image:1']);
  assert.deepEqual((await publish('CA==')).policyBlockedSourceIds, ['media:video:3']);
  await assert.rejects(publish('BA=='), /Ineligible media/);
  await assert.rejects(publish('EA=='), /Ineligible media/);
});

test('quarantined videos need an advertised capability and a matching replacement receipt', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'media-preserve-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const file = path.join(root, 'snapshot.json');
  const snapshot = { version: 1, replacement: true, partial: false,
    records: [{ id: 'feishu:healthy:video:0', media: { kind: 'video', startSeconds: 0, endSeconds: 1 } }],
    preserveFeishuVideoTokens: ['bad'] };
  await fs.writeFile(file, JSON.stringify(snapshot));
  const seen = [];
  const plan = { planned: true, warmBits: 'AA==', supportsFeishuVideoPreservation: true };
  const receiptDigest = crypto.createHash('sha256').update(JSON.stringify(['bad'])).digest('hex');
  const final = { replacement: true, failures: 0, preservedFeishuVideoTokensSha256: receiptDigest,
    preservedFeishuVideoTokenCount: 1, preservedVideoRecords: 2 };
  const execute = (planning = plan, receipt = final, failures = 0) => publishMedia(file, async payload => {
    seen.push(payload);
    return payload.planRecords ? planning : payload.replacement ? receipt : { failures };
  });
  await assert.rejects(publishMedia(file, () => assert.fail('ordinary CLI must not publish a preservation file'),
    { requirePreservation: false }), /preservation-specific CLI/);
  const result = await execute();
  assert.equal(result.finalized, true);
  assert.deepEqual(result.preservedFeishuVideoTokens, ['bad']);
  assert.equal(result.preservedVideoRecords, 2);
  assert.equal(seen.length, 3);
  assert.ok(seen.slice(0, 2).every(call => !Object.hasOwn(call, 'preserveFeishuVideoTokens')));
  assert.deepEqual(seen.at(-1).preserveFeishuVideoTokens, ['bad']);

  seen.length = 0;
  await assert.rejects(execute({ ...plan, supportsFeishuVideoPreservation: undefined }), /does not support/);
  assert.equal(seen.length, 1, 'an older server must not see a replacement request');
  seen.length = 0;
  await assert.rejects(execute(plan, final, 1), /pending retry/);
  assert.equal(seen.length, 2, 'a failed batch must block finalization');

  for (const receipt of [{ replacement: true }, { ...final, preservedFeishuVideoTokensSha256: 'wrong' }, { ...final, preservedFeishuVideoTokenCount: 2 },
    { ...final, failures: 1 }, { ...final, preservedVideoRecords: -1 }]) {
    await assert.rejects(execute(plan, receipt), /preservation receipt/i);
  }
  for (const invalid of [{ partial: true }, { replacement: false }, { preserveFeishuVideoTokens: ['bad', 'bad'] },
    { preserveFeishuVideoTokens: ['bad:'] }, { preserveFeishuVideoTokens: ['healthy'] }]) {
    await fs.writeFile(file, JSON.stringify({ ...snapshot, ...invalid }));
    await assert.rejects(publishMedia(file, () => assert.fail('invalid input must not reach the server')),
      /incomplete|preservation/i);
  }
});

test('full replacement finalizes healthy records with exact per-record deferrals', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'media-defer-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const file = path.join(root, 'snapshot.json');
  const records = ['feishu:bad:page:1', 'feishu:good:page:1'].map(id => ({ id, media: { kind: 'image' } }));
  const snapshot = { version: 1, replacement: true, partial: false, records, deferMediaFailures: true, deferredMediaKeys: [] };
  await fs.writeFile(file, JSON.stringify(snapshot));
  const calls = [];
  const execute = (supported, failures = [records[0].id], invalidReceipt = false) => publishMedia(file, async payload => {
    calls.push(payload);
    if (payload.planRecords) return { planned: true, warmBits: 'AA==', supportsMediaDeferral: supported };
    if (payload.replacement) {
      assert.deepEqual(payload.replacementRecords.map(row => row.id), records.map(row => row.id));
      assert.deepEqual(payload.deferredRecordIds, failures);
      return { replacement: true, failures: 0, deferredCounts: [1],
        deferredIdentitySha256: invalidReceipt ? 'wrong' : crypto.createHash('sha256').update(JSON.stringify([[], failures])).digest('hex') };
    }
    return { failures: failures.length, failedRecords: failures };
  }, { requireDeferral: true });
  await assert.rejects(execute(false), /does not support media deferral/);
  assert.equal(calls.length, 1);
  assert.deepEqual((await execute(true)).deferredRecordIds, [records[0].id]);
  await assert.rejects(execute(true, ['other']), /invalid.*failure receipt/i);
  await assert.rejects(execute(true, records.map(row => row.id)), /deferral budget/i);
  await assert.rejects(execute(true, undefined, true), /deferral receipt/i);
});
