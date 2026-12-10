import test from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { indexImage, currentImageIndex, needsImageIndex } from './image-index.mjs';
import { openFeishuMedia } from './preview.mjs';
import { mediaUsagePolicy } from './media-usage-policy.mjs';
import { retrieveImages } from './image-retrieval.mjs';
const payload = { content: '图片画面: 客房和床头牌', source_url: 'https://vcnnjnb870d6.feishu.cn/docx/abc',
  media: { kind: 'image', fileToken: 'abcdefghijklmnop' } };
const bytes = Buffer.from([255, 216, 0, 128]);
const options = text => ({ open: async () => new Response(bytes, { headers: { 'content-type': 'image/jpeg' } }),
  labeler: { config: { model: 'test' }, complete: async () => ({ output: { description: '客房双床与床头牌', text, face: false, prominentFace: false } }) } });

test('oversized Feishu originals are reduced for indexing without raising the preview limit', async context => {
  const original = execFileSync('ffmpeg', ['-v', 'error', '-f', 'lavfi', '-i', 'color=s=3200x2400',
    '-frames:v', '1', '-pix_fmt', 'rgb24', '-threads', '1', '-compression_level', '0',
    '-f', 'image2pipe', '-c:v', 'png', 'pipe:1'], { maxBuffer: 26 * 1024 ** 2, timeout: 15000 });
  assert.ok(original.length > 20 * 1024 ** 2);
  context.mock.method(globalThis, 'fetch', async () => new Response(original, { headers: {
    'content-type': 'image/png', 'content-length': String(original.length),
  } }));
  const source = { accessToken: 'test', tokenExpiresAt: Infinity };
  await assert.rejects(openFeishuMedia(source, { kind: 'image', type: 'medias', token: payload.media.fileToken }),
    error => error.status === 413);
  const next = await indexImage(payload, { source, labeler: { config: { model: 'test' },
    complete: async body => {
      const url = body.messages[1].content[0].image_url.url;
      assert.match(url, /^data:image\/jpeg;base64,/);
      const thumbnail = Buffer.from(url.split(',')[1], 'base64');
      assert.ok(thumbnail.length > 0 && thumbnail.length < 2 * 1024 ** 2);
      const dimensions = execFileSync('ffprobe', ['-v', 'error', '-show_entries', 'stream=width,height',
        '-of', 'csv=p=0', '-i', 'pipe:0'], { input: thumbnail, encoding: 'utf8' }).trim();
      assert.equal(dimensions, '1600,1200');
      return { output: { description: '实际缩略图', text: 'clean', face: false, prominentFace: false } };
    } } });
  assert.equal(next.media.imageIndex.description, '实际缩略图');
  assert.equal(next.media.imageIndex.contentHash, createHash('sha256').update(original).digest('hex'));
});

test('image indexing cancels a source that exceeds the hard byte limit without a content length', async () => {
  const chunk = Buffer.alloc(8 * 1024 ** 2);
  let cancelled = false;
  const body = new ReadableStream({ pull: controller => controller.enqueue(chunk),
    cancel: () => { cancelled = true; } });
  await assert.rejects(indexImage(payload, { open: async () => new Response(body, {
    headers: { 'content-type': 'image/png' },
  }), labeler: { complete: () => assert.fail('Over-limit content reached the model') } }), /indexing source limit/);
  assert.equal(cancelled, true);
});

test('a large JPEG panorama can be decoded at reduced resolution for indexing', async () => {
  const jpeg = execFileSync('ffmpeg', ['-v', 'error', '-f', 'lavfi', '-i', 'color=s=15296x4986',
    '-frames:v', '1', '-threads', '1', '-f', 'image2pipe', '-c:v', 'mjpeg', 'pipe:1'],
  { maxBuffer: 2 * 1024 ** 2, timeout: 15000 });
  // Real JPEG APP segments keep the fixture valid while exercising the byte
  // threshold without relying on JPEG compression ratio or committing a 21 MB file.
  const app = Buffer.alloc(65537);
  app.writeUInt16BE(0xffef, 0);
  app.writeUInt16BE(65535, 2);
  const original = Buffer.concat([jpeg.subarray(0, 2), ...Array(325).fill(app), jpeg.subarray(2)]);
  assert.ok(original.length > 20 * 1024 ** 2);
  const next = await indexImage(payload, {
    open: async () => new Response(original, { headers: { 'content-type': 'image/jpeg' } }),
    labeler: { config: { model: 'test' }, complete: async body => {
      const thumbnail = Buffer.from(body.messages[1].content[0].image_url.url.split(',')[1], 'base64');
      const dimensions = execFileSync('ffprobe', ['-v', 'error', '-show_entries', 'stream=width,height',
        '-of', 'csv=p=0', '-i', 'pipe:0'], { input: thumbnail, encoding: 'utf8' }).trim().split(',').map(Number);
      assert.equal(dimensions[0], 1600);
      assert.ok(Math.abs(dimensions[1] - 522) < 3);
      return { output: { description: '横向全景', text: 'clean', face: false, prominentFace: false } };
    } },
  });
  assert.equal(next.media.imageIndex.description, '横向全景');
  assert.equal(next.media.imageIndex.contentHash, createHash('sha256').update(original).digest('hex'));
});
test('versioned face evidence upgrades ambiguous legacy faces, not all indexed images', async () => {
  const next = await indexImage(payload, options('natural'));
  const legacy = face => ({ ...next, media: { ...next.media, imageIndex: { ...next.media.imageIndex, face, facePolicyVersion: undefined, prominentFace: undefined } } });
  assert.equal(needsImageIndex(legacy(false)), false);
  assert.equal(needsImageIndex(legacy(true)), true);
  const upgraded = await indexImage(legacy(true), options('natural'));
  assert.equal(upgraded.media.imageIndex.facePolicyVersion, 2);
  assert.equal(upgraded.media.imageIndex.prominentFace, false);
  assert.equal(needsImageIndex(upgraded), false);
  const malformed = options('natural');
  malformed.labeler.complete = async () => ({ output: { description: '人像', face: true, text: 'clean' } });
  await assert.rejects(indexImage(payload, malformed), /face policy/);
});
test('ingestion binds binary hash, reuses unchanged labels and invalidates changed source', async () => {
  const next = await indexImage(payload, options('natural'));
  assert.equal(next.media.imageIndex.contentHash, createHash('sha256').update(bytes).digest('hex'));
  assert.equal(await indexImage(next, {}), next);
  assert.equal(currentImageIndex({ ...next, source_updated_at: 'new' }), null);
  assert.equal(mediaUsagePolicy(next).usable, true);
  assert.equal(mediaUsagePolicy(next).hasPostproductionText, false);
  assert.equal(mediaUsagePolicy(next).hasVisibleText, true);
});
test('edited images blocked, uncertain images pending, malformed response fails ingestion', async () => {
  assert.equal(mediaUsagePolicy(await indexImage(payload, options('edited'))).usable, false);
  assert.equal(mediaUsagePolicy(await indexImage(payload, options('uncertain'))).usable, null);
  await assert.rejects(indexImage(payload, options('whatever')), /Invalid image indexing/);
});
test('ingestion never clears explicit manual or rights bans', async () => {
  const next = await indexImage(payload, options('natural'));
  for (const fields of [{ tags: ['人工禁用'] }, { status: 'rejected' }, { usage: { usable: false, reason: '版权未授权' } }]) {
    assert.equal(mediaUsagePolicy({ ...next, media: { ...next.media, ...fields } }).usable, false);
  }
});
test('query only embeds narration and restricts Qdrant to permitted tokens', async () => {
  const service = { models: { embed: async queries => { assert.deepEqual(queries, ['客房']); return [[1, 0]]; } },
    store: { config: { collection: 'test' }, api: async (_, options) => {
      const body = JSON.parse(options.body);
      assert.ok(body.filter.must.some(f => f.key === 'media.fileToken' && f.match.any[0] === 'abcdefghijklmnop'));
      return { result: { points: [{ payload: { media: { fileToken: 'abcdefghijklmnop' } } }, { payload: { media: { fileToken: 'foreign' } } }] } };
    } } };
  assert.deepEqual(await retrieveImages(service, { queries: ['客房'], tokens: ['abcdefghijklmnop'] }), { rankings: [['abcdefghijklmnop']] });
  await assert.rejects(retrieveImages(service, { queries: ['客房'], tokens: [] }), /Invalid/);
});

test('image search uses the existing authenticated public search route without reranking', async context => {
  const { createServer } = await import('./server.mjs');
  const server = createServer({ models: { baseUrl: 'https://embedding.test' },
    rerank: { url: 'https://luna.test/chat', model: 'test', apiKey: 'test' },
    source: {}, qdrant: { url: 'https://qdrant.test', collection: 'test' }, apiToken: 'search-test' });
  context.after(() => { server.closeAllConnections(); server.close(); });
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const realFetch = globalThis.fetch;
  context.mock.method(globalThis, 'fetch', async (url, options) => {
    if (String(url).startsWith('http://127.0.0.1')) return realFetch(url, options);
    if (String(url).includes('embeddings')) return Response.json({ data: [{ index: 0, embedding: [1] }] });
    assert.match(String(url), /points\/query/);
    return Response.json({ result: { points: [{ payload: { media: { fileToken: 'token12345' } } }] } });
  });
  const query = (body, token = 'search-test') => fetch('http://127.0.0.1:' + server.address().port + '/search', {
    method: 'POST', headers: { authorization: 'Bearer ' + token }, body: JSON.stringify(body),
  });
  const body = { mode: 'images', queries: ['客房'], tokens: ['token12345'] };
  assert.equal((await query(body, 'wrong')).status, 401);
  assert.equal((await query({ ...body, tokens: [] })).status, 400);
  const response = await query(body); assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { rankings: [['token12345']] });
});
