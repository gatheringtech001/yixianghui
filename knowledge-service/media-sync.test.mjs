import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import os from "node:os";
import { createHash } from 'node:crypto';
import { assertMediaIngestionComplete, formatMediaPublicationReceipt, mediaPoints, planMediaRecords, releasePublishedVideoSources, syncMedia } from "./media-sync.mjs";
import { publicationResult } from './publish-media.mjs';
import { contentHash } from './lib.mjs';
import { visualEvidence } from './visual-tags.mjs';
import { usageSourceHash } from './media-usage-policy.mjs';
import { imageRevision } from './image-index.mjs';
import { LunaImagePolicyBlocked, LunaReranker } from './luna.mjs';
import { releaseVideoSource, videoFrameTimes, videoRevision, videoSourceIdentity } from './video-index.mjs';
import { mediaDescriptor } from './preview.mjs';
import { backfillVideos } from './backfill-video-index.mjs';
const imageIndexer = async point => ({ ...point, payload: { ...point.payload, media: { ...point.payload.media,
  imageIndex: { version: 1, sourceRevision: imageRevision(point.payload), contentHash: 'a'.repeat(64),
    description: '餐桌和窗户', text: 'clean', face: false },
} } });

const record = { id: "base:image:hash", title: "基地餐厅", text: "画面中有餐桌和窗户。",
  sourceUrl: "https://vcnnjnb870d6.feishu.cn/docx/doc1", sourceUpdatedAt: "2026-09-05",
  media: { kind: "image", fileToken: "image-token" } };

test('Yuque video references publish transcript and frames as searchable evidence without a binary source', async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), 'video-reference-'));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const url = 'https://www.yuque.com/a/b/c';
  const video = { ...record, id: 'base:video:hash:0', text: '语音转写: 餐厅在二楼\n画面: 餐桌和窗户',
    sourceUrl: url, yuqueUrl: url, media: { kind: 'video', sourceMode: 'yuque_article', sha256: 'a'.repeat(64),
      startSeconds: 0, endSeconds: 30 } };
  const snapshot = { version: 1, createdAt: '2026-11-20T00:00:00Z', records: [video], partial: true,
    releaseVerifiedVideoSources: true };
  const stored = [];
  const result = await syncMedia({ snapshot, manifestFile: path.join(directory, 'manifest.json'), visualTagsDirectory: directory,
    videoIndexer: () => assert.fail('must not fetch or re-index a binary'),
    releaseVideoCache: () => assert.fail('must not release a nonexistent binary'),
    store: { async ensureCollection() {}, async upsert(rows) { stored.push(...rows); }, async deleteIds(ids) { assert.deepEqual(ids, []); } },
    models: { async embed(texts) { assert.match(texts.join(' '), /餐厅在二楼.*餐桌和窗户/s); return texts.map(() => [0.1]); } },
  });
  assert.equal(result.failures, 0);
  assert.equal(stored.length, 1);
  const { payload } = stored[0];
  assert.equal(payload.source_url, url);
  assert.equal(payload.media.usage.usable, false);
  assert.equal(payload.media.startSeconds, 0);
  assert.equal(payload.media.endSeconds, 30);
  assert.equal(mediaDescriptor({ media: payload.media, sourceUrl: payload.source_url }), null);
  assert.equal((await backfillVideos({ points: stored })).pending, 0);
  assert.throws(() => mediaPoints({ ...video, sourceUrl: url + '?signature=discard' }, snapshot.createdAt), /Invalid Yuque/);
  assert.throws(() => mediaPoints({ ...video, media: { ...video.media, fileToken: 'invalid' } }, snapshot.createdAt), /Invalid Yuque/);
  assert.throws(() => mediaPoints({ ...video, media: { ...video.media, kind: 'image' } }, snapshot.createdAt), /Invalid Yuque/);
});

test('cache release keeps a whole source when any sibling point is missing or stale', async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), 'video-cache-release-'));
  t.after(() => fs.rm(directory, { recursive: true, force: true }));
  const sources = path.join(directory, 'sources');
  await fs.mkdir(sources);
  const make = (token, segment) => ({
    ...record, id: `${token}:video:${segment}`, sourceUrl: `https://vcnnjnb870d6.feishu.cn/file/${token}`,
    media: { kind: 'video', fileToken: token, startSeconds: segment, endSeconds: segment + 1 },
  });
  const a = 'A'.repeat(22), b = 'B'.repeat(22);
  const snapshot = { createdAt: '2026-09-05T00:00:00Z', records: [make(a, 0), make(a, 1), make(b, 0)] };
  const manifest = { records: {}, failures: {} };
  const indexed = new Map(), files = new Map(), published = new Map();
  for (const row of snapshot.records) {
    const points = mediaPoints(row, snapshot.createdAt);
    manifest.records[row.id] = { sourceHash: contentHash(JSON.stringify(row)), pointIds: points.map(point => point.id) };
    for (const point of points) {
      const { payload } = point;
      payload.media = { ...payload.media, videoIndex: { version: 1, sourceRevision: videoRevision(payload),
        description: '有字幕', text: 'edited', face: false, evidenceSource: 'existing-edited-observations' } };
      indexed.set(point.id, point);
      if (row !== snapshot.records[1]) published.set(point.id, point);
      const file = path.join(sources, videoSourceIdentity(payload) + '.video');
      files.set(row.media.fileToken, file);
      await fs.writeFile(file, 'fixture');
    }
  }
  const resultFile = path.join(directory, 'result.json');
  await fs.writeFile(resultFile, '{}');
  const options = { snapshot, manifest, indexed, releaseSource: payload => releaseVideoSource(payload, directory),
    store: { config: { collection: 'fixture' },
      async api(route, request) {
        assert.equal(route, '/collections/fixture/points');
        return { result: JSON.parse(request.body).ids.map(id => published.get(id)).filter(Boolean) };
      } } };
  const first = await releasePublishedVideoSources(options);
  assert.equal(first.removedFiles, 1);
  assert.equal(first.retainedSources, 1);
  await fs.access(files.get(a));
  await assert.rejects(fs.access(files.get(b)), { code: 'ENOENT' });
  const sibling = indexed.get(manifest.records[snapshot.records[1].id].pointIds[0]);
  published.set(sibling.id, { ...sibling, payload: { ...sibling.payload, source_updated_at: 'old-revision' } });
  assert.equal((await releasePublishedVideoSources(options)).removedFiles, 0);
  published.set(sibling.id, sibling);
  assert.equal((await releasePublishedVideoSources(options)).removedFiles, 1);
  assert.equal(await fs.readFile(resultFile, 'utf8'), '{}');
  assert.equal((await releasePublishedVideoSources(options)).removedFiles, 0);
});

test('ingestion failure prevents vectors and manifest from being published', async context => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), 'image-ingestion-fail-'));
  context.after(() => fs.rm(directory, { recursive: true, force: true }));
  const manifestFile = path.join(directory, 'manifest.json');
  for (const imageIndexer of [null, async point => point, async () => { throw new Error('label service unavailable'); }]) {
    const result = await syncMedia({ imageIndexer, manifestFile, visualTagsDirectory: directory,
      snapshot: { version: 1, createdAt: '2026-09-05T00:00:00Z', records: [record] },
      store: { async ensureCollection() {}, async deleteIds() {} },
      models: { embed() { assert.fail('must not embed incomplete labels'); } },
    });
    assert.equal(result.failures, 1);
    assert.deepEqual(result.failedRecords, [record.id]);
    const manifest = JSON.parse(await fs.readFile(manifestFile, 'utf8'));
    assert.match(manifest.failures[record.id].error, /indexer|required|unavailable|current index/i);
    assert.equal(manifest.records[record.id], undefined);
  }
});

test('one failed new asset does not block other assets and succeeds on retry', async context => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), 'media-ingestion-retry-'));
  context.after(() => fs.rm(directory, { recursive: true, force: true }));
  const manifestFile = path.join(directory, 'manifest.json');
  const second = { ...record, id: 'base:image:second', title: '基地花园', media: { kind: 'image', fileToken: 'image-token-two' } };
  const stored = []; let failFirst = true;
  const options = { manifestFile, visualTagsDirectory: directory,
    imageIndexer: async point => {
      if (point.payload.source_id === `media:${record.id}` && failFirst) throw new Error('temporary label failure');
      return imageIndexer(point);
    },
    store: { config: { collection: 'test' }, async ensureCollection() {}, async upsert(rows) { stored.push(...rows); },
      async deleteIds() {}, async api() {} },
    models: { async embed(texts) { return texts.map(() => [0.1]); } },
  };
  const first = await syncMedia({ ...options, snapshot: { version: 1, createdAt: '2026-09-05T00:00:00Z', records: [record, second] } });
  assert.equal(first.failures, 1); assert.equal(first.changedRecords, 1);
  assert.equal(stored[0].payload.source_id, `media:${second.id}`);
  failFirst = false;
  const retry = await syncMedia({ ...options, snapshot: { version: 1, createdAt: '2026-09-05T00:00:00Z', records: [record, second] } });
  assert.equal(retry.failures, 0); assert.equal(retry.changedRecords, 1);
  const manifest = JSON.parse(await fs.readFile(manifestFile, 'utf8'));
  assert.equal(manifest.failures[record.id], undefined);
  assert.ok(manifest.records[record.id]); assert.ok(manifest.records[second.id]);
});

test('production publication cannot report success while ingestion has failed records', () => {
  assert.throws(() => assertMediaIngestionComplete({ failures: 1 }), /ingestion incomplete/i);
  assert.deepEqual(assertMediaIngestionComplete({ failures: 0, changedRecords: 2 }), { failures: 0, changedRecords: 2 });
});

test('policy-blocked image is isolated, omitted from finalization by exact hash, and retried after change', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'media-policy-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const other = { ...record, id: 'base:image:other' };
  const changed = { ...record, text: 'updated input' };
  const points = new Map();
  let blocked = false, calls = 0;
  const base = { version: 1, createdAt: '2026-10-19T00:00:00Z' };
  const options = { manifestFile: path.join(root, 'manifest.json'), visualTagsDirectory: root,
    imageIndexer: async point => {
      if (point.payload.source_id === 'media:' + record.id && !point.text.includes('updated input')) {
        calls++;
        if (blocked) throw new LunaImagePolicyBlocked('policy rejection');
      }
      return imageIndexer(point);
    },
    store: { config: { collection: 'test' }, async ensureCollection() {},
      async upsert(rows) { rows.forEach(row => points.set(row.id, row)); },
      async deleteIds(ids) { ids.forEach(id => points.delete(id)); },
      async api(route, request) { return { result: JSON.parse(request.body).ids.map(id => points.get(id)).filter(Boolean) }; } },
    models: { async embed(texts) { return texts.map(() => [0.1]); } },
  };
  const batch = records => syncMedia({ ...options, snapshot: { ...base, records, partial: true } });
  const final = records => syncMedia({ ...options, snapshot: { ...base, records: [], replacement: true,
    replacementRecords: records.map(r => ({ id: r.id, sourceHash: contentHash(JSON.stringify(r)) })) } });
  await batch([record]);
  blocked = true;
  const mixed = await batch([other, record]);
  assert.equal(mixed.failures, 0); assert.equal(mixed.policyBlocked, 1); assert.equal(mixed.changedRecords, 1);
  assert.equal(mixed.policyBits, 'Ag==');
  assert.equal(points.has(mediaPoints(record, base.createdAt)[0].id), false);
  assert.equal((await batch([record])).policyBlocked, 1);
  assert.equal(calls, 2);
  await assert.rejects(final([changed, other]), /outdated/);
  assert.equal((await final([record, other])).policyBits, 'AQ==');
  await batch([changed, other]);
  assert.equal((await final([changed, other])).policyBlocked, 0);
  assert.equal(points.size, 2);
});

test('replacement finalization checks all hashes and points before deleting only owned stale media', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'media-replace-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const points = new Map([['unrelated-product', { id: 'unrelated-product', payload: { source_type: 'mysql_catalog' } }]]);
  const manifestFile = path.join(root, 'manifest.json');
  const options = { imageIndexer, manifestFile, visualTagsDirectory: root,
    store: { config: { collection: 'test' }, async ensureCollection() {},
      async upsert(rows) { rows.forEach(row => points.set(row.id, row)); },
      async deleteIds(ids) { ids.forEach(id => points.delete(id)); },
      async api(route, request) { return { result: JSON.parse(request.body).ids.map(id => points.get(id)).filter(Boolean) }; } },
    models: { async embed(texts) { return texts.map(() => [0.1]); } },
  };
  const old = { ...record, id: 'old:image:hash' };
  const base = { version: 1, createdAt: '2026-10-19T00:00:00Z', failures: [] };
  await syncMedia({ ...options, snapshot: { ...base, partial: true, records: [old, record] } });
  const final = { ...base, replacement: true, records: [], replacementRecords: [
    { id: record.id, sourceHash: contentHash(JSON.stringify(record)) }] };
  await assert.rejects(syncMedia({ ...options, snapshot: { ...final, partial: true } }), /incomplete/);
  await assert.rejects(syncMedia({ ...options, snapshot: { ...final, replacementRecords: [{ id: record.id, sourceHash: 'f'.repeat(64) }] } }), /outdated/);
  assert.equal(points.size, 3);
  const id = mediaPoints(record, base.createdAt)[0].id, point = points.get(id);
  points.delete(id);
  await assert.rejects(syncMedia({ ...options, snapshot: final }), /readback incomplete/);
  assert.ok(points.has(mediaPoints(old, base.createdAt)[0].id));
  points.set(id, point);
  const result = await syncMedia({ ...options, snapshot: final });
  assert.equal(result.removedRecords, 1);
  assert.equal(Object.keys(result).some(key => key.startsWith('preserved')), false);
  assert.ok(points.has('unrelated-product')); assert.ok(points.has(id)); assert.equal(points.size, 2);
  assert.equal((await syncMedia({ ...options, snapshot: final })).removedRecords, 0);
});

test('replacement preserves only canonical Feishu video segments with matching stored video points', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'media-preserve-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const token = 'bad_A-1';
  const segment = seconds => `feishu:${token}:video:${seconds}`;
  const keep = [segment(0), segment(30)];
  const retired = segment(60);
  const wrongKind = segment(90), wrongToken = segment(120), wrongStart = segment(150), wrongOwner = segment(240);
  const missing = segment(180), partial = segment(210);
  const prune = [retired, `feishu:${token}0:video:0`, `feishu:${token}:image:0`, `yuque:${token}:video:0`,
    `feishu:${token}:video`, segment('030'), segment('-1'), segment('1.5'), segment('30:extra'), segment(''),
    wrongKind, wrongToken, wrongStart, wrongOwner, missing, partial, 'old:image:hash'];
  const submitted = `feishu:${token}0:video:30`;
  const sourceHash = 'a'.repeat(64);
  const all = [submitted, ...keep, ...prune];
  const records = Object.fromEntries(all.map(id => [id, { sourceHash, pointIds: [id + ':point'] }]));
  records[partial].pointIds.push(partial + ':point-2');
  records[wrongOwner].pointIds = [submitted + ':point'];
  const point = id => ({ id: id + ':point', payload: { source_type: 'yuque_media', source_id: `media:${id}`,
    media: { kind: id === wrongKind ? 'image' : 'video', fileToken: id === wrongToken ? 'other-token' : id.split(':')[1],
      startSeconds: id === wrongStart ? 90 : Number(id.split(':').at(-1)) } } });
  const stored = all.filter(id => id !== missing && id !== wrongOwner);
  const points = new Map(stored.map(id => [id + ':point', point(id)]));
  const manifestFile = path.join(root, 'manifest.json');
  const priorManifest = JSON.stringify({ version: 1, records });
  await fs.writeFile(manifestFile, priorManifest);
  const registry = path.join(root, 'retired.json');
  await fs.writeFile(registry, JSON.stringify({ version: 1, sourceIds: ['media:' + retired] }));
  const previous = process.env.KNOWLEDGE_RETIRED_SOURCES_FILE;
  process.env.KNOWLEDGE_RETIRED_SOURCES_FILE = registry;
  t.after(() => { if (previous === undefined) delete process.env.KNOWLEDGE_RETIRED_SOURCES_FILE; else process.env.KNOWLEDGE_RETIRED_SOURCES_FILE = previous; });
  const preserveFeishuVideoTokens = [token];
  const snapshot = { version: 1, createdAt: '2026-12-09T00:00:00Z', replacement: true, partial: false, records: [],
    replacementRecords: [{ id: submitted, sourceHash }], preserveFeishuVideoTokens };
  const options = { manifestFile, snapshot, models: {}, store: {
    config: { collection: 'fixture' }, async ensureCollection() {},
    async deleteIds(ids) { ids.forEach(id => points.delete(id)); },
    async api(route, request) {
      assert.equal(route, '/collections/fixture/points');
      const { ids, with_payload, with_vector } = JSON.parse(request.body);
      assert.equal(with_payload, true);
      assert.equal(with_vector, false);
      assert.ok(!ids.includes(retired + ':point'));
      return { result: ids.map(id => points.get(id)).filter(Boolean) };
    },
  } };
  points.delete(submitted + ':point');
  await assert.rejects(syncMedia(options), /readback incomplete/);
  assert.deepEqual([...points.keys()], stored.filter(id => id !== submitted).map(id => id + ':point'));
  assert.equal(await fs.readFile(manifestFile, 'utf8'), priorManifest);
  points.set(submitted + ':point', point(submitted));
  const result = await syncMedia(options);
  assert.equal(result.replacement, true);
  assert.deepEqual(new Set(points.keys()), new Set([submitted, ...keep].map(id => id + ':point')));
  assert.equal(result.preservedVideoRecords, 2);
  assert.equal(result.removedRecords, prune.length);
  const manifest = JSON.parse(await fs.readFile(manifestFile, 'utf8'));
  assert.deepEqual(manifest.records, Object.fromEntries([submitted, ...keep].map(id => [id, records[id]])));
  const ordinary = { ...snapshot };
  delete ordinary.preserveFeishuVideoTokens;
  const cleared = await syncMedia({ ...options, snapshot: ordinary });
  assert.equal(Object.hasOwn(cleared, 'preservedVideoRecords'), false);
  assert.deepEqual([...points.keys()], [submitted + ':point']);
});

test('maximum preservation token list round-trips through the bounded compact stdout receipt', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'media-preserve-stdout-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const manifestFile = path.join(root, 'manifest.json');
  const sourceHash = 'a'.repeat(64);
  const id = 'current:image:0';
  await fs.writeFile(manifestFile, JSON.stringify({ records: { [id]: { sourceHash, pointIds: ['current-point'] } } }));
  const tokens = Array.from({ length: 256 }, (_, i) => createHash('sha512').update(`receipt-token-${i}`).digest('hex'));
  const snapshot = { version: 1, createdAt: '2026-12-09T00:00:00Z', replacement: true, partial: false, records: [],
    replacementRecords: [{ id, sourceHash }], preserveFeishuVideoTokens: tokens };
  const result = await syncMedia({ manifestFile, snapshot, store: { config: { collection: 'fixture' },
    async ensureCollection() {}, async api() { return { result: [{ id: 'current-point', payload: { source_type: 'yuque_media' } }] }; } } });
  const publicationHash = contentHash(JSON.stringify(snapshot));
  const receipt = formatMediaPublicationReceipt({ ...result, publicationHash }, true);
  assert.ok(Buffer.byteLength(receipt + '\n') <= 4096);
  const parsed = publicationResult({ output: receipt + '\n' }, publicationHash);
  assert.ok(parsed);
  assert.equal(parsed.mediaReceiptTooLarge, undefined);
  assert.equal(parsed.preservedFeishuVideoTokenCount, 256);
  assert.equal(parsed.preservedFeishuVideoTokensSha256,
    createHash('sha256').update(JSON.stringify([...tokens].sort()), 'utf8').digest('hex'));
  assert.equal(parsed.preservedVideoRecords, 0);
  assert.equal(Object.hasOwn(parsed, 'preservedFeishuVideoTokens'), false);
});

test('Feishu video preservation rejects invalid tokens and contradictory submissions before store access', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'media-preserve-invalid-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const manifestFile = path.join(root, 'manifest.json');
  const final = { version: 1, createdAt: '2026-12-09T00:00:00Z', records: [], replacement: true, partial: false,
    replacementRecords: [{ id: 'other:image:0', sourceHash: 'a'.repeat(64) }] };
  const sync = snapshot => syncMedia({ snapshot, manifestFile, store: { ensureCollection() { assert.fail('unexpected store access'); } } });
  for (const invalid of [undefined, null, 'token', [], [''], [42], ['a', 'a'], ['a:video'], ['a\n'], ['a '], ['中文'],
    ['a'.repeat(129)], Array.from({ length: 257 }, (_, i) => `token_${i}`), Array(1)]) {
    await assert.rejects(sync({ ...final, preserveFeishuVideoTokens: invalid }), /preserveFeishuVideoTokens/);
  }
  for (const replacement of [false, undefined, 1]) {
    await assert.rejects(sync({ ...final, replacement, preserveFeishuVideoTokens: ['token'] }), /replacement finalization/);
  }
  for (const partial of [true, undefined, null, 0]) {
    await assert.rejects(sync({ ...final, partial, preserveFeishuVideoTokens: ['token'] }), /replacement finalization/);
  }
  await assert.rejects(sync({ ...final, preserveFeishuVideoTokens: ['token'],
    replacementRecords: [{ ...final.replacementRecords[0], id: 'feishu:token:video:30' }] }), /conflicts/);
  await assert.rejects(fs.access(manifestFile), { code: 'ENOENT' });
});

test('read-only plan advertises Feishu video preservation without changing warm-bit semantics', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'media-plan-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const manifestFile = path.join(root, 'manifest.json');
  const sourceHash = 'a'.repeat(64);
  const planRecords = ['warm', 'missing', 'blocked', 'failed'].map(id => ({ id, sourceHash, kind: 'video' }));
  const plan = () => planMediaRecords({ planRecords, manifestFile });
  assert.deepEqual(await plan(), { planned: true, warmBits: 'AA==', supportsFeishuVideoPreservation: true, supportsMediaDeferral: true });
  await assert.rejects(fs.access(manifestFile), { code: 'ENOENT' });
  const original = JSON.stringify({ records: { warm: { sourceHash }, failed: { sourceHash } },
    policyBlocked: { blocked: { sourceHash, reason: 'foundry_video_content_policy' } }, failures: { failed: {} } });
  await fs.writeFile(manifestFile, original);
  assert.deepEqual(await plan(), { planned: true, warmBits: 'BQ==', supportsFeishuVideoPreservation: true, supportsMediaDeferral: true });
  assert.equal(await fs.readFile(manifestFile, 'utf8'), original);
});

test('Foundry-blocked video segments do not suppress a sibling or hide retryable failures', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'video-policy-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const make = i => ({ ...record, id: 'base:video:file:' + i, text: '真实客房画面',
    media: { kind: 'video', fileToken: 'abcdefghijklmnop', startSeconds: i, endSeconds: i + 1 },
    sourceUrl: 'https://vcnnjnb870d6.feishu.cn/file/abcdefghijklmnop' });
  const [blocked, sibling, retryable] = [0, 1, 2].map(make);
  const points = new Map();
  const luna = new LunaReranker({ url: 'https://luna.test/chat', model: 'test' });
  let blockedCalls = 0;
  t.mock.method(globalThis, 'fetch', async () => {
    blockedCalls++;
    return Response.json({ error: { code: 'content_policy_violation' } }, { status: 400 });
  });
  const base = { version: 1, createdAt: '2026-10-19T00:00:00Z' };
  const options = { manifestFile: path.join(root, 'manifest.json'), visualTagsDirectory: root,
    videoIndexer: async point => {
      const { payload } = point;
      if (payload.media.startSeconds === 0 && !point.text.includes('新版本')) await luna.complete({}, 'video_ingestion');
      if (payload.media.startSeconds === 2) throw new Error('Luna rerank upstream HTTP 400');
      payload.media = { ...payload.media, videoIndex: { version: 1, sourceRevision: videoRevision(payload),
        contentHash: 'a'.repeat(64), description: '真实客房画面', text: 'clean', face: false,
        evidenceSource: 'original-video-frames', frames: videoFrameTimes(payload.media).map(time => ({
          time, description: '真实客房画面', text: 'clean', face: false, tags: ['客房'],
        })) } };
      if (payload.media.startSeconds === 1) payload.media.usageReview = {
        version: 1, sourceHash: usageSourceHash(payload), exclusive: false, reason: '单独复核无基地标志',
      };
      return point;
    },
    store: { config: { collection: 'test' }, async ensureCollection() {},
      async upsert(rows) { rows.forEach(row => points.set(row.id, row)); },
      async deleteIds(ids) { ids.forEach(id => points.delete(id)); },
      async api(route, request) { return { result: JSON.parse(request.body).ids.map(id => points.get(id)).filter(Boolean) }; } },
    models: { async embed(texts) { return texts.map(() => [0.1]); } },
  };
  const batch = records => syncMedia({ ...options, snapshot: { ...base, records, partial: true } });
  const final = records => syncMedia({ ...options, snapshot: { ...base, records: [], replacement: true,
    replacementRecords: records.map(r => ({ id: r.id, kind: r.media.kind, sourceHash: contentHash(JSON.stringify(r)) })) } });
  const result = await batch([blocked, sibling]);
  assert.deepEqual(result.failedRecords, []);
  assert.equal(result.policyBlocked, 1);
  assert.deepEqual([...points.values()].map(point => point.payload.source_id), ['media:' + sibling.id]);
  assert.equal([...points.values()][0].payload.media.usage.exclusive, true);
  const retryResult = await batch([blocked, sibling, retryable]);
  assert.deepEqual(retryResult.failedRecords, [retryable.id]);
  assert.equal((await batch([blocked])).policyBlocked, 1);
  assert.equal(blockedCalls, 1);
  await assert.rejects(final([blocked, sibling, retryable]), /outdated/);
  const revised = { ...blocked, text: '新版本' };
  await assert.rejects(final([revised, sibling]), /outdated/);
  assert.equal((await final([blocked, sibling])).policyBits, 'AQ==');
  await batch([revised]);
  assert.equal((await final([revised, sibling])).policyBlocked, 0);
  assert.equal(points.size, 2);
});

test('finalization names exact previously retired identities rather than pretending they were published', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'media-retired-receipt-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const registry = path.join(root, 'retired.json');
  await fs.writeFile(registry, JSON.stringify({ version: 1, sourceIds: ['media:' + record.id] }));
  const previous = process.env.KNOWLEDGE_RETIRED_SOURCES_FILE;
  process.env.KNOWLEDGE_RETIRED_SOURCES_FILE = registry;
  t.after(() => { if (previous === undefined) delete process.env.KNOWLEDGE_RETIRED_SOURCES_FILE; else process.env.KNOWLEDGE_RETIRED_SOURCES_FILE = previous; });
  const result = await syncMedia({ manifestFile: path.join(root, 'manifest.json'),
    snapshot: { version: 1, createdAt: '2026-10-29T00:00:00Z', records: [], replacement: true,
      replacementRecords: [{ id: record.id, sourceHash: contentHash(JSON.stringify(record)) }] },
    store: { ensureCollection: async () => {} }, models: {} });
  assert.deepEqual(result.retiredSourceIds, ['media:' + record.id]); assert.equal(result.replacement, true);
});

test("media points keep file identity and video timestamps", () => {
  const point = mediaPoints({ ...record, media: { kind: "video", startSeconds: 30, endSeconds: 60 } }, "2026-09-05")[0];
  assert.equal(point.payload.media.startSeconds, 30);
  assert.equal(point.payload.source_type, "yuque_media");
  assert.match(point.payload.source_id, /^media:/);
  assert.throws(() => mediaPoints({ ...record, sourceUrl: "http://wrong.test" }, "2026-09-05"));
});

test('later metadata synchronization preserves verified visual labels', async context => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), 'media-tag-preserve-'));
  context.after(() => fs.rm(directory, { recursive: true, force: true }));
  const point = mediaPoints(record, '2026-09-05')[0];
  const annotation = { version: 1, sourceHash: contentHash(point.payload.content), evidence: visualEvidence(point.payload.content),
    tags: [{ name: '餐桌', category: 'objects', evidence: 0 }] };
  await fs.writeFile(path.join(directory, `${point.id}.json`), JSON.stringify(annotation));
  const stored = [];
  const options = { imageIndexer, visualTagsDirectory: directory, manifestFile: path.join(directory, 'manifest.json'),
    store: { config: { collection: 'test' }, async ensureCollection() {}, async upsert(rows) { stored.push(...rows); },
      async deleteIds() {}, async api(route, request) { stored.push(...JSON.parse(request.body).payload.media.tags); } },
    models: { async embed(texts) { return texts.map(() => [1]); } } };
  const snapshot = { version: 1, createdAt: '2026-09-05T00:00:00Z', records: [record] };
  await syncMedia({ ...options, snapshot });
  assert.ok(stored[0].payload.media.tags.includes('餐桌'));
  assert.equal(stored[0].payload.media.usage.exclusive, true);
  await syncMedia({ ...options, snapshot: { ...snapshot, records: [{ ...record, sourceUrl: 'https://vcnnjnb870d6.feishu.cn/docx/new' }] } });
  assert.ok(stored.includes('餐桌'));
});

test("media sync is incremental and missing records are not automatically deleted", async (context) => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), "yxh-media-"));
  context.after(() => fs.rm(directory, { recursive: true, force: true }));
  const points = new Map([["existing-product", {}]]);
  let embeds = 0;
  const options = { imageIndexer, manifestFile: path.join(directory, "manifest.json"),
    store: { config: { collection: "test" }, async ensureCollection() {},
      async upsert(rows) { for (const row of rows) points.set(row.id, row); },
      async deleteIds(ids) { for (const id of ids) points.delete(id); }, async api() {} },
    models: { async embed(texts) { embeds++; return texts.map(() => [0.1]); } } };
  const snapshot = { version: 1, createdAt: "2026-09-05T00:00:00Z", records: [record], failures: [] };
  assert.equal((await syncMedia({ ...options, snapshot })).changedRecords, 1);
  assert.equal((await syncMedia({ ...options, snapshot })).changedRecords, 0);
  assert.equal(embeds, 1);
  const moved = { ...snapshot, records: [{ ...record, sourceUrl: "https://vcnnjnb870d6.feishu.cn/docx/doc2" }] };
  assert.equal((await syncMedia({ ...options, snapshot: moved })).payloadUpdates, 1);
  assert.equal(embeds, 1);
  const missing = await syncMedia({ ...options, snapshot: { ...snapshot, records: [] } });
  assert.equal(missing.missingCandidates, 1);
  assert.equal(points.size, 2);
});

test('deferral finalization protects a prior record, permits missing old coverage, prunes only stale records', async t => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'defer-media-'));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const manifestFile = path.join(root, 'manifest.json');
  const createdAt = '2026-12-15T00:00:00Z';
  const sourceHash = 'a'.repeat(64);
  const old = 'feishu:retry:page:1', fresh = 'feishu:new:page:1';
  const pages = ['feishu:local:page:1', 'feishu:local:video:30'];
  const stale = 'feishu:local-other:page:1';
  // Large enough to allow three isolated exceptions, without relying on a
  // production collection or weakening the runtime's failure budget.
  const healthy = Array.from({length: 300}, (_, i) => 'healthy:' + i);
  const records = Object.fromEntries([...healthy, old, stale, ...pages].map(id =>
    [id, { sourceHash, pointIds: ['point:' + id] }]));
  const failures = Object.fromEntries([old, fresh].map(id =>
    [id, { snapshotAt: createdAt, sourceHash, error: 'Feishu HTTP 400' }]));
  const point = id => ({ id: 'point:' + id, payload: { source_type: 'yuque_media', source_id: 'media:' + id } });
  const points = new Map(Object.keys(records).map(id => [point(id).id, point(id)]));
  const original = JSON.stringify({ version: 1, records, failures });
  await fs.writeFile(manifestFile, original);
  const snapshot = { version: 1, records: [], createdAt, replacement: true, partial: false,
    replacementRecords: [...healthy, old, fresh].map(id => ({ id, sourceHash })),
    deferredMediaKeys: ['feishu:local:'], deferredRecordIds: [fresh, old] };
  const deleted = [];
  const store = { config: { collection: 'fixture' }, async ensureCollection() {},
    async api(_route, request) {
      return { result: JSON.parse(request.body).ids.map(id => points.get(id)).filter(Boolean) };
    }, async deleteIds(ids) { deleted.push(...ids); ids.forEach(id => points.delete(id)); } };
  const run = value => syncMedia({ snapshot: value, store, models: {}, manifestFile });
  await assert.rejects(run({ ...snapshot, deferredRecordIds: [healthy[0]] }), /current, isolated/);
  await assert.rejects(run({ ...snapshot, replacement: false }), /invalid media deferral/i);
  points.delete(point(old).id);
  await assert.rejects(run(snapshot), /Deferred media point readback incomplete/);
  assert.deepEqual(deleted, []);
  assert.equal(await fs.readFile(manifestFile, 'utf8'), original);
  points.set(point(old).id, point(old));
  const result = await run(snapshot);
  assert.equal(result.replacement, true);
  assert.deepEqual(result.deferredCounts, [2, 0, 1]);
  assert.deepEqual(deleted, [point(stale).id]);
  const saved = JSON.parse(await fs.readFile(manifestFile, 'utf8'));
  assert.deepEqual(saved.failures, failures);
  assert.ok(saved.records[old]);
  assert.ok(!saved.records[fresh]);

  // A later successful index for this source retires its failure normally.
  const fixed = { id: fresh, title: 'Fixed photo', text: 'observed photo',
    sourceUrl: 'https://vcnnjnb870d6.feishu.cn/file/example', media: { kind: 'pdf' } };
  await syncMedia({ snapshot: { version: 1, createdAt, records: [fixed], partial: true },
    manifestFile, store: { ...store, async upsert() {} },
    models: { async embed(input) { return input.map(() => [1]); } } });
  const repaired = JSON.parse(await fs.readFile(manifestFile, 'utf8'));
  assert.ok(repaired.records[fresh]);
  assert.ok(!repaired.failures[fresh]);
});
