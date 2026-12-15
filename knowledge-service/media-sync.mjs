import fs from "node:fs/promises";
import { deflateRawSync } from 'node:zlib';
import { pathToFileURL } from "node:url";
import { chunkDocument, contentHash, pointId, sparseVector } from "./lib.mjs";
import { AzureModels, QdrantStore } from "./service.mjs";
import { loadRetiredSources } from "./retired-sources.mjs";
import { readVisualTagRecord, enrichPayload } from './visual-tags.mjs';
import { applyFileUsagePolicies, applyMediaUsagePolicy, readUsageReview } from './media-usage-policy.mjs';
import { prepareImageIndex } from './image-index.mjs';
import { currentImageIndex } from './image-index.mjs';
import { FeishuSource } from './service.mjs';
import { LunaImagePolicyBlocked, LunaVideoPolicyBlocked, LunaReranker } from './luna.mjs';
import { prepareVideoIndex, currentVideoIndex, releaseVideoSource, videoSourceIdentity, buildVideoCacheDirectory } from './video-index.mjs';
import { mediaDescriptor } from './preview.mjs';

const policyReason = kind => kind === 'image' ? 'foundry_image_content_policy'
  : kind === 'video' ? 'foundry_video_content_policy' : null;

export function isMediaPolicyBlocked(entry, hash, kind = 'image') {
  const reason = policyReason(kind);
  return !!reason && entry?.sourceHash === hash && entry.reason === reason;
}

async function readMediaManifest(file) {
  try { return JSON.parse(await fs.readFile(file, 'utf8')); }
  catch (error) {
    if (error.code !== 'ENOENT') throw error;
    return { version: 1, records: {} };
  }
}

export const supportsMediaDeferral = true;

export async function planMediaRecords({ planRecords, manifestFile }) {
  const manifest = await readMediaManifest(manifestFile);
  const bits = Buffer.alloc(Math.ceil(planRecords.length / 8));
  planRecords.forEach(({ id, sourceHash, kind }, i) => {
    if (!manifest.failures?.[id] && (manifest.records[id]?.sourceHash === sourceHash ||
        isMediaPolicyBlocked(manifest.policyBlocked?.[id], sourceHash, kind))) bits[i >> 3] |= 1 << (i % 8);
  });
  return { planned: true, warmBits: bits.toString('base64'), supportsFeishuVideoPreservation: true, supportsMediaDeferral };
}

const feishuVideoIdentity = id => /^feishu:([A-Za-z0-9_-]{1,128}):video:(0|[1-9][0-9]*)$/.exec(id);

const readMediaPointBatch = (store, ids) => store.api(
  `/collections/${encodeURIComponent(store.config.collection)}/points`, {
    method: 'POST', body: JSON.stringify({ ids, with_payload: true, with_vector: false }),
  });

async function readPreservedVideoRecords({ manifest, retired, tokens, store }) {
  const candidates = [];
  for (const [id, entry] of Object.entries(manifest.records)) {
    const sourceId = `media:${id}`;
    const identity = feishuVideoIdentity(id);
    if (retired.has(sourceId) || !identity || !tokens.has(identity[1]) || !entry.pointIds?.length) continue;
    candidates.push({ id, sourceId, token: identity[1], start: identity[2], pointIds: entry.pointIds });
  }
  // Legacy manifests do not have media payloads. Fetch their points separately:
  // a missing old point makes only its own segment ineligible for preservation.
  const ids = [...new Set(candidates.flatMap(row => row.pointIds))];
  const points = new Map();
  for (let offset = 0; offset < ids.length; offset += 100) {
    const batch = ids.slice(offset, offset + 100);
    const { result } = await readMediaPointBatch(store, batch);
    if (!Array.isArray(result)) throw new Error('Invalid preserved video point readback');
    for (const point of result) {
      if (!batch.includes(point?.id) || points.has(point.id)) throw new Error('Invalid preserved video point readback');
      points.set(point.id, point.payload);
    }
  }
  const retained = new Set(), foreignPoints = new Map();
  for (const { id, sourceId, token, start, pointIds } of candidates) {
    const foreign = new Set(pointIds.filter(pointId => points.has(pointId) &&
      (points.get(pointId)?.source_type !== 'yuque_media' || points.get(pointId)?.source_id !== sourceId)));
    if (foreign.size) foreignPoints.set(id, foreign);
    if (!foreign.size && pointIds.every(pointId => {
      const media = points.get(pointId)?.media;
      return media?.kind === 'video' && media.sourceMode !== 'yuque_article' && media.fileToken === token &&
        Number.isSafeInteger(media.startSeconds) && String(media.startSeconds) === start;
    })) retained.add(id);
  }
  return { retained, foreignPoints };
}

// Local analysis failures name a source file; a server-side failure names an
// exact submitted record. Delimiter-bound keys cannot protect neighboring
// files, other documents, or arbitrary generations.
const keyMatches = (key, id) => key.endsWith(':') ? id.startsWith(key) : key === id;
const localDeferralKey = /^(?:feishu:[A-Za-z0-9_-]{1,128}:|[A-Za-z0-9_-]{1,128}:(?:image:[a-f0-9]{64}|video:[a-f0-9]{64}:))$/;

async function readDeferredCoverage({ manifest, retired, keys, remoteIds, store }) {
  const selectors = [...keys, ...remoteIds];
  const counts = selectors.map(() => 0);
  const retained = new Set(), owners = new Map();
  for (const [id, entry] of Object.entries(manifest.records)) {
    const i = selectors.findIndex(key => keyMatches(key, id));
    if (i < 0 || retired.has(`media:${id}`)) continue;
    if (!entry.pointIds?.length) throw new Error('Invalid previous media checkpoint');
    for (const pointId of entry.pointIds) {
      if (owners.has(pointId)) throw new Error('Duplicate previous media point');
      owners.set(pointId, `media:${id}`);
    }
    retained.add(id);
    counts[i]++;
  }
  const ids = [...owners.keys()];
  for (let offset = 0; offset < ids.length; offset += 100) {
    const batch = new Set(ids.slice(offset, offset + 100));
    const { result } = await readMediaPointBatch(store, [...batch]);
    if (!Array.isArray(result) || result.length !== batch.size || result.some(point =>
        !batch.delete(point?.id) || point.payload?.source_type !== 'yuque_media' ||
        point.payload.source_id !== owners.get(point.id))) {
      throw new Error('Deferred media point readback incomplete');
    }
  }
  return { retained, counts, digest: contentHash(JSON.stringify([keys, remoteIds])) };
}

const policyKind = record => record.media?.sourceMode === 'yuque_article' ? 'yuque_article' : record.media?.kind;

export function mediaPoints(record, createdAt) {
  if (!record || !/^[A-Za-z0-9:_-]{1,250}$/.test(record.id) || typeof record.text !== "string"
      || !["image", "video", "pdf"].includes(record.media?.kind)) throw new Error("Invalid media record");
  const source = new URL(record.sourceUrl);
  if (record.media.sourceMode === 'yuque_article') {
    if (record.media.kind !== 'video' || !['https://www.yuque.com', 'https://yuque.com'].includes(source.origin)
      || source.username || source.password || source.search || source.hash
      || !/^\/[A-Za-z0-9_-]+\/[A-Za-z0-9_-]+\/[A-Za-z0-9_-]+\/?$/.test(source.pathname)
      || record.yuqueUrl !== record.sourceUrl || 'fileToken' in record.media || 'url' in record.media
      || !/^[a-f0-9]{64}$/.test(record.media.sha256 ?? '')) throw new Error('Invalid Yuque video article reference');
  } else if (source.protocol !== "https:" || source.hostname !== "vcnnjnb870d6.feishu.cn") throw new Error("Invalid media source");
  if (record.media.kind === "video" && (!Number.isFinite(record.media.startSeconds)
      || !Number.isFinite(record.media.endSeconds) || record.media.startSeconds < 0
      || record.media.endSeconds <= record.media.startSeconds)) throw new Error("Invalid video time range");
  const sourceId = `media:${record.id}`;
  return chunkDocument(record.title, `媒体类型: ${record.media.kind}\n${record.text}`).map((part) => ({
    id: pointId(sourceId, part.index), text: part.text,
    payload: { source_type: "yuque_media", source_id: sourceId, title: record.title,
      content: part.text, chunk_index: part.index, source_url: record.sourceUrl,
      permission_scope: "internal", snapshot_at: createdAt, source_updated_at: record.sourceUpdatedAt,
      media: record.media, yuque_url: record.yuqueUrl ?? "" },
  }));
}

// The authoritative publisher keeps every segment for the same source
// together. A single valid segment does not authorize releasing the source.
export async function releasePublishedVideoSources({ snapshot, manifest, indexed, store, releaseSource = releaseVideoSource }) {
  const grouped = new Map(), expected = new Map(), readback = new Map();
  for (const record of snapshot.records.filter(row => row.media.kind === 'video' && row.media.sourceMode !== 'yuque_article')) {
    const points = mediaPoints(record, snapshot.createdAt);
    if (!points.length) throw new Error('Empty video point set');
    const key = videoSourceIdentity(points[0].payload);
    const group = grouped.get(key) ?? { key, payload: points[0].payload, ids: [], ready: true };
    grouped.set(key, group);
    const entry = manifest.records[record.id];
    if (manifest.failures[record.id] || entry?.sourceHash !== contentHash(JSON.stringify(record))
        || entry.pointIds?.length !== points.length || points.some(point => !entry.pointIds.includes(point.id))) {
      group.ready = false;
      continue;
    }
    for (const point of points) {
      const prepared = currentVideoIndex(indexed.get(point.id)?.payload ?? {});
      if (!prepared) group.ready = false;
      group.ids.push(point.id);
      expected.set(point.id, { sourceId: point.payload.source_id, url: point.payload.source_url, revision: prepared?.sourceRevision });
    }
  }
  const ids = [...grouped.values()].filter(group => group.ready).flatMap(group => group.ids);
  for (let offset = 0; offset < ids.length; offset += 100) {
    const batch = new Set(ids.slice(offset, offset + 100));
    const result = await store.api(`/collections/${encodeURIComponent(store.config.collection)}/points`, {
      method: 'POST', body: JSON.stringify({ ids: [...batch], with_payload: true, with_vector: false }),
    });
    if (!Array.isArray(result.result)) throw new Error('Invalid video publication readback');
    for (const { id, payload } of result.result) {
      if (!batch.has(id) || readback.has(id)) throw new Error('Unexpected video publication readback');
      readback.set(id, payload);
    }
  }
  const stats = { checkedSources: grouped.size, verifiedSources: 0, removedFiles: 0, freedBytes: 0, retainedSources: 0, errors: 0 };
  for (const { key, payload, ready, ids } of grouped.values()) {
    if (!ready || !ids.length || ids.some(id => {
      const saved = readback.get(id), want = expected.get(id);
      return saved?.source_type !== 'yuque_media' || saved.source_id !== want.sourceId
        || saved.source_url !== want.url || !mediaDescriptor({ media: saved.media, sourceUrl: saved.source_url })
        || videoSourceIdentity(saved) !== key || currentVideoIndex(saved)?.sourceRevision !== want.revision;
    })) {
      stats.retainedSources++;
      continue;
    }
    stats.verifiedSources++;
    try {
      const bytes = await releaseSource(payload);
      if (bytes !== null) { stats.removedFiles++; stats.freedBytes += bytes; }
    } catch { stats.errors++; }
  }
  return stats;
}

export async function syncMedia({ snapshot, store, models, manifestFile, visualTagsDirectory, releaseVideoCache, videoSourceCache,
  videoIndexer = point => prepareVideoIndex(point, {
    sourceCache: videoSourceCache,
    source: new FeishuSource({ appId: process.env.FEISHU_APP_ID, appSecret: process.env.FEISHU_APP_SECRET }),
    labeler: new LunaReranker({ url: process.env.LUNA_RERANK_URL, apiKey: process.env.LUNA_RERANK_KEY, model: process.env.LUNA_RERANK_MODEL }),
  }),
  imageIndexer = point => prepareImageIndex(point, {
    source: new FeishuSource({ appId: process.env.FEISHU_APP_ID, appSecret: process.env.FEISHU_APP_SECRET }),
    labeler: new LunaReranker({ url: process.env.LUNA_RERANK_URL, apiKey: process.env.LUNA_RERANK_KEY, model: process.env.LUNA_RERANK_MODEL }),
  }) }) {
  if (snapshot.version !== 1 || !Array.isArray(snapshot.records) || !Number.isFinite(Date.parse(snapshot.createdAt))) {
    throw new Error("Invalid media snapshot");
  }
  if (new Set(snapshot.records.map((record) => record.id)).size !== snapshot.records.length) throw new Error("Duplicate media IDs");
  if (snapshot.replacement && (snapshot.partial || snapshot.failures?.length ||
      !Array.isArray(snapshot.replacementRecords) || !snapshot.replacementRecords.length ||
      snapshot.records.length || new Set(snapshot.replacementRecords.map(row => row.id)).size !== snapshot.replacementRecords.length ||
      snapshot.replacementRecords.some(row => !/^[A-Za-z0-9:_-]{1,250}$/.test(row.id) || !/^[a-f0-9]{64}$/.test(row.sourceHash)))) {
    throw new Error('Invalid or incomplete media replacement finalization');
  }
  let preservedTokens;
  if (Object.hasOwn(snapshot, 'preserveFeishuVideoTokens')) {
    if (snapshot.replacement !== true || snapshot.partial !== false) {
      throw new Error('preserveFeishuVideoTokens requires replacement finalization with partial:false');
    }
    const tokens = snapshot.preserveFeishuVideoTokens;
    if (!Array.isArray(tokens) || tokens.length < 1 || tokens.length > 256) {
      throw new Error('Invalid preserveFeishuVideoTokens');
    }
    preservedTokens = new Set();
    for (const token of tokens) {
      if (typeof token !== 'string' || !token.length || token.length > 128 || /[^A-Za-z0-9_-]/.test(token) ||
          preservedTokens.has(token)) throw new Error('Invalid preserveFeishuVideoTokens');
      preservedTokens.add(token);
    }
    if (snapshot.replacementRecords.some(({ id }) => preservedTokens.has(feishuVideoIdentity(id)?.[1]))) {
      throw new Error('preserveFeishuVideoTokens conflicts with a submitted replacement identity');
    }
  }
  const deferring = Object.hasOwn(snapshot, 'deferredMediaKeys') || Object.hasOwn(snapshot, 'deferredRecordIds');
  const keys = snapshot.deferredMediaKeys;
  const remoteIds = snapshot.deferredRecordIds;
  let submittedById;
  if (deferring) {
    if (snapshot.replacement !== true || snapshot.partial !== false
        || !Array.isArray(keys) || !Array.isArray(remoteIds)
        || new Set(keys).size !== keys.length || new Set(remoteIds).size !== remoteIds.length
        || keys.some(key => typeof key !== 'string' || !localDeferralKey.test(key))) {
      throw new Error('Invalid media deferral finalization');
    }
    submittedById = new Map(snapshot.replacementRecords.map(row => [row.id, row]));
    if (keys.length + remoteIds.length > Math.min(32, Math.max(1, Math.floor(submittedById.size / 100)))
        || keys.some(key => snapshot.replacementRecords.some(({ id }) => keyMatches(key, id)))
        || remoteIds.some(id => !submittedById.has(id)) || remoteIds.length >= submittedById.size) {
      throw new Error('Invalid media deferral identities or budget');
    }
  }
  const retired = await loadRetiredSources();
  const submittedRecords = snapshot.replacement ? snapshot.replacementRecords : snapshot.records;
  const retiredSourceIds = submittedRecords
    .map(row => 'media:' + row.id).filter(id => retired.has(id));
  const retiredRecords = snapshot.records.filter(record => retired.has(`media:${record.id}`)).length;
  snapshot = { ...snapshot, records: snapshot.records.filter(record => !retired.has(`media:${record.id}`)) };
  const manifest = await readMediaManifest(manifestFile);
  manifest.failures = manifest.failures && typeof manifest.failures === 'object' ? manifest.failures : {};
  manifest.policyBlocked = Object.assign(Object.create(null), manifest.policyBlocked);
  if (manifest.createdAt && snapshot.createdAt < manifest.createdAt) throw new Error("Stale media snapshot");
  const deferred = new Set(remoteIds ?? []);
  for (const id of deferred) {
    const failure = manifest.failures[id];
    if (retired.has(`media:${id}`) || failure?.sourceHash !== submittedById.get(id).sourceHash
        || failure.snapshotAt !== snapshot.createdAt
        || /\bHTTP (?:401|403|429|5\d\d)\b|no space left|permission denied/i.test(failure.error)) {
      throw new Error('Media deferral requires a current, isolated ingestion failure: ' + id);
    }
  }
  const pending = [];
  const jobs = [];
  const sourceHash = record => contentHash(JSON.stringify(record));
  const isQuarantined = (id, hash, kind) => isMediaPolicyBlocked(manifest.policyBlocked[id], hash, kind);
  const quarantined = new Set();
  for (const record of snapshot.records) {
    if (isQuarantined(record.id, sourceHash(record), policyKind(record))) quarantined.add(record.id);
  }
  const allPoints = [];
  const recordByPoint = new Map();
  const ingestionFailures = new Map();
  for (const record of snapshot.records) {
    try {
      const points = mediaPoints(record, snapshot.createdAt);
      if (!points.length) throw new Error('Empty media point set');
      for (const point of points) {
        allPoints.push(point);
        recordByPoint.set(point.id, record.id);
      }
    } catch (error) {
      // A malformed payload with a valid source ID is a record error, not
      // authority to omit other records or prune without a deferral receipt.
      ingestionFailures.set(record.id, error.message);
    }
  }
  const failRecord = (point, error) => {
    const recordId = recordByPoint.get(point.id);
    if (!recordId || ingestionFailures.has(recordId)) return;
    ingestionFailures.set(recordId, error instanceof Error ? error.message : String(error));
  };
  const videoPoints = new Map();
  for (const point of allPoints.filter(p => p.payload.media.kind === 'video' && p.payload.media.sourceMode !== 'yuque_article')) {
    const recordId = recordByPoint.get(point.id);
    if (quarantined.has(recordId) || ingestionFailures.has(recordId)) continue;
    try {
      if (typeof videoIndexer !== 'function') throw new Error('Video ingestion indexer is required');
      const labels = await readVisualTagRecord(point.id, visualTagsDirectory);
      if (labels?.sourceHash === contentHash(point.payload.content)) point.payload = enrichPayload(point.payload, labels);
      const prepared = await videoIndexer(point);
      if (!currentVideoIndex(prepared.payload)) throw new Error('Video ingestion returned no current index');
      videoPoints.set(point.id, prepared);
    } catch (error) {
      if (error instanceof LunaVideoPolicyBlocked) quarantined.add(recordId);
      else failRecord(point, error);
    }
  }
  const eligiblePoints = allPoints.filter(point => !quarantined.has(recordByPoint.get(point.id)));
  // A blocked segment never becomes a searchable point, but cannot erase
  // source-wide restrictions (e.g. unreviewed exclusivity or known subtitles).
  const blockedVideoEvidence = allPoints.filter(point => point.payload.media.kind === 'video'
    && quarantined.has(recordByPoint.get(point.id)) && !videoPoints.has(point.id));
  const reviews = new Map(await Promise.all(eligiblePoints.map(async point => {
    try { return [point.id, await readUsageReview(point)]; }
    catch (error) { failRecord(point, error); return [point.id, undefined]; }
  })));
  const policies = new Map(applyFileUsagePolicies(eligiblePoints, reviews).map(point => [point.id, point.payload.media.usage]));
  let payloadUpdates = 0;
  for (const record of snapshot.records) {
    if (ingestionFailures.has(record.id) || quarantined.has(record.id)) continue;
    const points = mediaPoints(record, snapshot.createdAt);
    try {
      for (const point of points) {
        const labels = await readVisualTagRecord(point.id, visualTagsDirectory);
        if (labels?.sourceHash === contentHash(point.payload.content)) {
          point.payload = enrichPayload(point.payload, labels);
          point.text = point.payload.content;
        }
        point.payload = applyMediaUsagePolicy(point.payload, policies.get(point.id));
        if (reviews.get(point.id)) point.payload.media.usageReview = reviews.get(point.id);
        if (point.payload.media.kind === 'image') {
          if (typeof imageIndexer !== 'function') throw new Error('Image ingestion indexer is required');
          Object.assign(point, await imageIndexer(point));
          if (!currentImageIndex(point.payload)) throw new Error('Image ingestion returned no current index');
          point.text = point.payload.media.imageIndex.description;
          point.payload = applyMediaUsagePolicy(point.payload);
        }
        if (point.payload.media.kind === 'video' && point.payload.media.sourceMode !== 'yuque_article') {
          const review = point.payload.media.usageReview;
          const indexed = videoPoints.get(point.id);
          if (!indexed) throw new Error('Video ingestion index is unavailable');
          Object.assign(point, indexed);
          if (review) point.payload.media.usageReview = review;
          point.text = point.payload.media.videoIndex.description;
          const siblings = [...videoPoints.values(), ...blockedVideoEvidence]
            .filter(p => p.id !== point.id && p.payload.media?.fileToken === point.payload.media.fileToken);
          point.payload = applyFileUsagePolicies([point, ...siblings], reviews)[0].payload;
        }
      }
    } catch (error) {
      if (record.media.kind === 'image' && error instanceof LunaImagePolicyBlocked) {
        quarantined.add(record.id);
        continue;
      }
      failRecord(points[0], error); continue;
    }
    delete manifest.failures[record.id];
    const textHash = contentHash(JSON.stringify(points.map((point) => point.text)));
    const metadataHash = contentHash(JSON.stringify({ record, media: points.map(point => point.payload.media) }));
    const saved = manifest.records[record.id];
    if (saved?.textHash === textHash && saved.metadataHash === metadataHash) continue;
    if (saved?.textHash === textHash) {
      for (const point of points) await store.api(`/collections/${store.config.collection}/points/payload?wait=true`, {
        method: "POST", body: JSON.stringify({ points: [point.id], payload: point.payload }),
      });
      manifest.records[record.id] = { ...saved, sourceHash: sourceHash(record), metadataHash };
      payloadUpdates++;
      continue;
    }
    pending.push(...points);
    jobs.push({ id: record.id, sourceHash: sourceHash(record), textHash, metadataHash,
      pointIds: points.map((point) => point.id), end: pending.length });
  }
  await store.ensureCollection();
  let completed = 0;
  const save = async () => {
    await fs.writeFile(`${manifestFile}.next`, JSON.stringify(manifest), { mode: 0o600 });
    await fs.rename(`${manifestFile}.next`, manifestFile);
  };
  const failedAt = new Date().toISOString();
  for (const id of quarantined) {
    const record = snapshot.records.find(row => row.id === id);
    const hash = sourceHash(record);
    const prior = manifest.records[id];
    const kind = policyKind(record);
    if (!isQuarantined(id, hash, kind) || prior?.pointIds?.length) {
      const pointIds = mediaPoints(record, snapshot.createdAt).map(p => p.id);
      await store.deleteIds([...new Set([...(prior?.pointIds ?? []), ...pointIds])]);
      manifest.policyBlocked[id] = { sourceHash: hash, reason: policyReason(kind), blockedAt: failedAt };
    }
    delete manifest.records[id];
    delete manifest.failures[id];
  }
  for (const [id, error] of ingestionFailures) {
    const record = snapshot.records.find(item => item.id === id);
    manifest.failures[id] = { error, failedAt, snapshotAt: snapshot.createdAt,
      sourceHash: record ? sourceHash(record) : undefined };
  }
  if (ingestionFailures.size || quarantined.size) await save();
  for (let offset = 0; offset < pending.length; offset += 16) {
    const batch = pending.slice(offset, offset + 16);
    const vectors = await models.embed(batch.map((point) => point.text));
    if (vectors.length !== batch.length) throw new Error("Media embedding count mismatch");
    await store.upsert(batch.map(({ id, text, payload }, index) => ({ id, payload,
      vector: { dense: vectors[index], lexical: sparseVector(text) } })));
    while (jobs[completed]?.end <= offset + batch.length) {
      const job = jobs[completed++];
      const prior = manifest.records[job.id]?.pointIds ?? [];
      await store.deleteIds(prior.filter((id) => !job.pointIds.includes(id)));
      manifest.records[job.id] = { sourceHash: job.sourceHash, textHash: job.textHash,
        metadataHash: job.metadataHash, pointIds: job.pointIds };
    }
    await save();
  }
  const policyBlockedSourceIds = snapshot.replacement
    ? snapshot.replacementRecords.filter(row => !retired.has(`media:${row.id}`) &&
      !manifest.failures[row.id] && !manifest.records[row.id] &&
      isQuarantined(row.id, row.sourceHash, row.kind)).map(row => `media:${row.id}`)
    : [...quarantined].map(id => `media:${id}`);
  const policyExcluded = new Set(policyBlockedSourceIds);
  const expected = snapshot.replacementRecords?.filter(row => !retired.has(`media:${row.id}`) &&
    !policyExcluded.has(`media:${row.id}`) && !deferred.has(row.id));
  if (deferring && (keys.length || remoteIds.length) && !expected.length) {
    throw new Error('No healthy media to finalize');
  }
  if (snapshot.replacement) {
    for (const row of expected) {
      if (manifest.failures[row.id] || manifest.records[row.id]?.sourceHash !== row.sourceHash ||
          !manifest.records[row.id]?.pointIds?.length) throw new Error('Media replacement batch is missing or outdated: ' + row.id);
    }
    // Confirm vectors really exist before retiring the previous generation.
    const ids = expected.flatMap(row => manifest.records[row.id].pointIds);
    for (let offset = 0; offset < ids.length; offset += 100) {
      const batch = ids.slice(offset, offset + 100);
      const result = await readMediaPointBatch(store, batch);
      if (!Array.isArray(result.result) || result.result.length !== batch.length ||
          new Set(result.result.map(point => point.id)).size !== batch.length ||
          result.result.some(point => !batch.includes(point.id) || point.payload?.source_type !== 'yuque_media')) {
        throw new Error('Replacement point readback incomplete');
      }
    }
  }
  const current = new Set(snapshot.replacement ? expected.map(row => row.id) : snapshot.records.map(record => record.id));
  const preservation = preservedTokens && await readPreservedVideoRecords({ manifest, retired, tokens: preservedTokens, store });
  for (const id of preservation?.retained ?? []) current.add(id);
  const deferral = deferring && await readDeferredCoverage({ manifest, retired, keys, remoteIds, store });
  for (const id of deferral?.retained ?? []) current.add(id);
  for (const id of deferred) current.add(id); // Keep the failure evidence when there is no prior record.
  const missingCandidates = snapshot.partial ? [] : Object.keys(manifest.records).filter(id => !current.has(id));
  let removedRecords = 0;
  for (const [id, saved] of Object.entries(manifest.records)) {
    if (!retired.has(`media:${id}`) && !(snapshot.replacement && !current.has(id))) continue;
    // A legacy candidate with conflicting point ownership is not retained,
    // but its stale manifest entry must not delete another source's points.
    const foreign = preservation?.foreignPoints.get(id);
    await store.deleteIds(foreign ? saved.pointIds.filter(pointId => !foreign.has(pointId)) : saved.pointIds);
    delete manifest.records[id];
    delete manifest.failures[id];
    removedRecords++;
  }
  if (snapshot.replacement) {
    for (const id of Object.keys(manifest.failures)) if (!current.has(id)) delete manifest.failures[id];
    for (const id of Object.keys(manifest.policyBlocked)) {
      if (!policyExcluded.has(`media:${id}`)) delete manifest.policyBlocked[id];
    }
    manifest.replacedAt = snapshot.createdAt;
  }
  manifest.createdAt = snapshot.createdAt;
  await save();
  let videoCacheCleanup;
  if (releaseVideoCache && snapshot.releaseVerifiedVideoSources === true && !snapshot.replacement
      && snapshot.records.some(row => row.media?.kind === 'video')) {
    try {
      videoCacheCleanup = await releasePublishedVideoSources({ snapshot, manifest, indexed: videoPoints,
        store, releaseSource: releaseVideoCache });
    } catch {
      // Cache housekeeping must not turn a verified media publication into a failure.
      videoCacheCleanup = { errors: 1 };
    }
  }
  let policyBits;
  if (policyExcluded.size) {
    // Bind each bit to the submitted order, before retired records are filtered.
    policyBits = Buffer.alloc(Math.ceil(submittedRecords.length / 8));
    submittedRecords.forEach(({ id }, i) => {
      if (policyExcluded.has(`media:${id}`)) policyBits[i >> 3] |= 1 << (i % 8);
    });
  }
  return { records: snapshot.records.length, indexedPoints: pending.length, changedRecords: completed,
    payloadUpdates, retiredRecords, removedRecords, replacement: snapshot.replacement === true, missingCandidates: missingCandidates.length,
    failures: (snapshot.failures?.length ?? 0) + ingestionFailures.size, failedRecords: [...ingestionFailures.keys()],
    failureDetails: [...ingestionFailures].slice(0, 5).map(([id, error]) => ({ id, error })), retiredSourceIds,
    policyBlocked: policyExcluded.size,
    ...(preservation ? {
      preservedFeishuVideoTokensSha256: contentHash(JSON.stringify([...preservedTokens].sort())),
      preservedFeishuVideoTokenCount: preservedTokens.size,
      preservedVideoRecords: preservation.retained.size,
    } : {}),
    ...(deferral ? { deferredIdentitySha256: deferral.digest, deferredCounts: deferral.counts } : {}),
    ...(videoCacheCleanup ? { videoCacheCleanup } : {}),
    ...(policyBits ? { policyBits: policyBits.toString('base64') } : {}) };
}

export function assertMediaIngestionComplete(result) {
  if (result.failures) throw new Error(`Media ingestion incomplete: ${result.failures} record(s) failed`);
  return result;
}

export function formatMediaPublicationReceipt(receipt, compact = false) {
  const raw = JSON.stringify(receipt);
  const stdoutLimit = 4096; // Run Command instanceView retains only the last 4 KiB.
  if (!compact || Buffer.byteLength(raw) < stdoutLimit) return raw;
  const encoded = JSON.stringify({ compressedMediaReceipt: deflateRawSync(raw).toString('base64') });
  if (Buffer.byteLength(encoded) < stdoutLimit && Buffer.byteLength(raw) <= 1024 * 1024) return encoded;
  return JSON.stringify({ publicationHash: receipt.publicationHash, mediaReceiptTooLarge: true });
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const bytes = await fs.readFile(process.argv[2], "utf8");
  const snapshot = JSON.parse(bytes);
  // Old in-flight ARM publisher commands keep their original path. New
  // commands opt in for both downloads and verified release.
  const videoSourceCache = process.argv.includes('--video-cache-on-build-disk') ? buildVideoCacheDirectory : undefined;
  const result = await syncMedia({ snapshot, videoSourceCache,
    releaseVideoCache: payload => releaseVideoSource(payload, undefined, videoSourceCache),
    manifestFile: "/var/lib/yixianghui-knowledge/media-manifest.json",
    store: new QdrantStore({ url: process.env.QDRANT_URL, apiKey: process.env.QDRANT_API_KEY,
      collection: process.env.QDRANT_COLLECTION, dimensions: Number(process.env.EMBEDDING_DIMENSIONS) }),
    models: new AzureModels({ baseUrl: process.env.AZURE_OPENAI_BASE_URL, apiKey: process.env.AZURE_OPENAI_KEY,
      apiVersion: process.env.AZURE_OPENAI_API_VERSION, embeddingModel: process.env.AZURE_EMBEDDING_MODEL }),
  });
  const compact = process.argv[3] === '--compact-receipt';
  const receipt = { ...result, failedRecords: result.failedRecords.slice(0, compact ? 32 : 3),
    failureDetails: result.failureDetails.slice(0, 3).map(row => ({ ...row, error: row.error.slice(0, 160) })),
    publicationHash: contentHash(bytes) };
  if (!compact && !result.replacement) delete receipt.policyBits; // Older publishers never requested batch identities.
  console.log(formatMediaPublicationReceipt(receipt, compact));
  assertMediaIngestionComplete(result);
}
