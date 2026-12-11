import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import os from "node:os";
import { assertMediaIngestionComplete, mediaPoints, releasePublishedVideoSources, syncMedia } from "./media-sync.mjs";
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
  assert.ok(points.has('unrelated-product')); assert.ok(points.has(id)); assert.equal(points.size, 2);
  assert.equal((await syncMedia({ ...options, snapshot: final })).removedRecords, 0);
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
