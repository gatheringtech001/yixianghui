import fs from "node:fs";
import zlib from "node:zlib";
import crypto from "node:crypto";
import { spawnSync } from "node:child_process";
import { pathToFileURL } from "node:url";
import { fileURLToPath } from 'node:url';

const COMMAND_URL = "https://management.azure.com/subscriptions/3475925c-a76c-4904-850e-8071a6bed970/resourceGroups/gatheringtech/providers/Microsoft.Compute/virtualMachines/gatheringtech/runCommands/yxh-media-sync?api-version=2024-11-01";

const MAX_PACKED_BYTES = 600_000;
const MAX_COLD_WORK = 128;
const sourceHash = record => crypto.createHash('sha256').update(JSON.stringify(record)).digest('hex');
const recordIdentity = record => ({ id: record.id, sourceHash: sourceHash(record),
  kind: record.media?.sourceMode === 'yuque_article' ? 'yuque_article' : record.media?.kind });
const safeDetail = value => String(value || '').replace(/https?:\/\/\S+/g, '[url]')
  .replace(/(?:Bearer\s+|(?:api[-_]?key|token|secret|password)[=:]\s*)[^\s,;]+/gi, '[redacted]').slice(-1800);
const transientArm = error => /URLError|TimeoutError|ConnectionResetError|RemoteDisconnected|ETIMEDOUT|HTTP (?:408|429|500|502|503|504)\b/i.test(error?.message || '');

export function publicationResult(view, hash) {
  for (const line of String(view?.output || '').trim().split('\n').reverse()) {
    try {
      let result = JSON.parse(line);
      if (typeof result?.compressedMediaReceipt === 'string') {
        if (Buffer.byteLength(line) >= 4096) continue;
        const packed = Buffer.from(result.compressedMediaReceipt, 'base64');
        if (packed.toString('base64') !== result.compressedMediaReceipt) continue;
        result = JSON.parse(zlib.inflateRawSync(packed, { maxOutputLength: 1024 * 1024 }).toString('utf8'));
      }
      if (result?.publicationHash === hash) return result;
    } catch {}
  }
  return null; // ARM can briefly return the preceding command's successful instanceView.
}

export function publicationBatches(snapshot, warmIds = new Set()) {
  const groups = new Map();
  for (const record of snapshot.records) {
    // Keep sibling video evidence together so a subtitle ban cannot be lost at a batch boundary.
    const key = record.media?.kind === 'video' ? 'video:' + (record.media.sha256 || record.media.fileToken || record.id) : 'record:' + record.id;
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push(record);
  }
  const work = record => warmIds.has(record.id) ? 0 : record.media?.kind === 'video'
    ? Math.max(1, Math.ceil((record.media.endSeconds - record.media.startSeconds) / 2) + 1) : 1;
  const batches = []; let batch = [], cost = 0;
  const pack = groups => {
    const records = groups.flat();
    if (zlib.gzipSync(JSON.stringify({ ...snapshot, records })).length <= MAX_PACKED_BYTES) {
      batches.push(records); return;
    }
    if (groups.length === 1) throw new Error('A media asset group exceeds transport limits');
    const middle = Math.ceil(groups.length / 2);
    pack(groups.slice(0, middle)); pack(groups.slice(middle));
  };
  for (const group of groups.values()) {
    const extra = group.reduce((sum, record) => sum + work(record), 0);
    if (batch.length && cost + extra > MAX_COLD_WORK) {
      pack(batch); batch = []; cost = 0;
    }
    batch.push(group); cost += extra;
  }
  if (batch.length) pack(batch);
  return batches;
}

function azure(args, input) {
  let result = spawnSync("az", args, { input, encoding: "utf8", timeout: 90_000, maxBuffer: 1024 * 1024 });
  if (result.error?.code === 'ENOENT') {
    const value = flag => args[args.indexOf(flag) + 1];
    result = spawnSync('python3', [fileURLToPath(new URL('./arm-command.py', import.meta.url))], {
      input: JSON.stringify({ method: value('--method'), url: value('--url'), body: input, output: value('-o') }),
      encoding: 'utf8', timeout: 90_000, maxBuffer: 1024 * 1024,
    });
  }
  if (result.status !== 0) throw new Error('Azure command failed: ' + safeDetail(result.error?.code || result.stderr || 'nonzero exit'));
  return result.stdout;
}

export async function publishSnapshot(snapshot, { command = azure, wait = ms => new Promise(resolve => setTimeout(resolve, ms)), attempts = 96 } = {}) {
  const raw = Buffer.from(JSON.stringify(snapshot));
  if (snapshot.version !== 1 || !Array.isArray(snapshot.records)) throw new Error("Invalid snapshot");
  if (snapshot.retireDocumentSlugs && (snapshot.records.length || snapshot.replacement || !snapshot.partial || snapshot.refreshText !== false)) {
    throw new Error('Document media retirement cannot publish or replace other records');
  }
  const hash = crypto.createHash("sha256").update(raw).digest("hex");
  const parts = zlib.gzipSync(raw).toString("base64").match(/.{1,40000}/g);
  const script = `set -eu
umask 077
exec 9>/var/lib/yixianghui-knowledge/media-publication.lock
flock -n 9 || { echo 'Another media publication owns the remote lock' >&2; exit 75; }
cd /opt/yixianghui-knowledge
${Object.hasOwn(snapshot, 'deferredMediaKeys') ? `node --input-type=module <<'CHECK_DEFERRAL'
import { supportsMediaDeferral } from './media-sync.mjs';
if (supportsMediaDeferral !== true) throw Error('Remote indexer lacks media deferral');
CHECK_DEFERRAL
` : ''}node <<'DECODE'
const fs=require('fs'),z=require('zlib'),c=require('crypto');
const packed=Array.from({length:${parts.length}},(_,i)=>process.env['MEDIA_PART_'+i]).join('');
const bytes=z.gunzipSync(Buffer.from(packed,'base64'));
if(c.createHash('sha256').update(bytes).digest('hex')!=='${hash}')throw Error('Transport checksum mismatch');
if (${snapshot.textOnly === true || !!snapshot.retireDocumentSlugs}) process.exit(0);
fs.writeFileSync('/var/lib/yixianghui-knowledge/media-snapshot.json.next',bytes,{mode:0o600});
fs.renameSync('/var/lib/yixianghui-knowledge/media-snapshot.json.next','/var/lib/yixianghui-knowledge/media-snapshot.json');
DECODE
cd /opt/yixianghui-knowledge
if ${snapshot.retireDocumentSlugs ? 'true' : 'false'}; then
node --env-file=/etc/yixianghui-knowledge.env --input-type=module <<'RETIRE'
import fs from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { syncMedia } from './media-sync.mjs';
import { QdrantStore } from './service.mjs';
const file = '/var/lib/yixianghui-knowledge/media-manifest.json';
const manifest = JSON.parse(await fs.readFile(file, 'utf8'));
const snapshot = ${snapshot.retireDocumentSlugs ? JSON.stringify(snapshot) : '{}'};
const slugs = new Set(snapshot.retireDocumentSlugs);
const target = sourceId => {
  const [scope, slug, kind] = sourceId.split(':');
  return scope === 'media' && slugs.has(slug) && ['image','video'].includes(kind);
};
const entries = Object.entries(manifest.records).filter(([id]) => target('media:' + id));
const store = new QdrantStore({ url: process.env.QDRANT_URL, apiKey: process.env.QDRANT_API_KEY,
  collection: process.env.QDRANT_COLLECTION, dimensions: Number(process.env.EMBEDDING_DIMENSIONS) });
const route = '/collections/' + encodeURIComponent(store.config.collection) + '/points';
const ids = entries.flatMap(([id, row]) => row.pointIds.map(pointId => [pointId, 'media:' + id]));
const points = new Map(ids);
if (points.size !== ids.length) throw Error('Retirement contains conflicting point identities');
const read = async ids => {
  const response = await store.api(route, { method: 'POST', body: JSON.stringify({ ids, with_payload: true, with_vector: false }) });
  if (!Array.isArray(response.result)) throw Error('Invalid retirement readback');
  return response.result;
};
const all = [...points.keys()];
for (let i = 0; i < all.length; i += 100) {
  for (const point of await read(all.slice(i,i+100))) {
    if (point.payload?.source_type !== 'yuque_media' || point.payload?.source_id !== points.get(point.id)
        || !target(point.payload.source_id)) throw Error('Retirement point is not bound to a removed document');
  }
}
const temp = await fs.mkdtemp(join(tmpdir(), 'yxh-retired-'));
const registry = join(temp, 'retired.json');
try {
  await fs.writeFile(registry, JSON.stringify({ version: 1, sourceIds: entries.map(([id]) => 'media:' + id) }), { mode: 0o600 });
  process.env.KNOWLEDGE_RETIRED_SOURCES_FILE = registry;
  const result = await syncMedia({ snapshot, store, models: {}, manifestFile: file });
  if (result.removedRecords !== entries.length || result.replacement || result.failures) throw Error('Incomplete scoped retirement');
  for (let i = 0; i < all.length; i += 100)
    if ((await read(all.slice(i,i+100))).length) throw Error('Retired media points still present');
  console.log(JSON.stringify({ documentMediaRetirementComplete: true, removedRecords: result.removedRecords,
    checkedPoints: all.length, publicationHash: '${hash}' }));
} finally {
  await fs.unlink(registry).catch(e => { if (e.code !== 'ENOENT') throw e; });
  await fs.rmdir(temp);
}
RETIRE
exit 0
fi
if ${snapshot.planRecords ? 'true' : 'false'}; then
node --input-type=module <<'PLAN'
import fs from 'node:fs';
import * as indexer from './media-sync.mjs';
const snapshot=JSON.parse(fs.readFileSync('/var/lib/yixianghui-knowledge/media-snapshot.json','utf8'));
const manifestFile='/var/lib/yixianghui-knowledge/media-manifest.json';
let plan;
if (typeof indexer.planMediaRecords === 'function') {
  plan = await indexer.planMediaRecords({planRecords:snapshot.planRecords,manifestFile});
} else {
  let manifest={records:{}};try{manifest=JSON.parse(fs.readFileSync(manifestFile,'utf8'))}catch(e){if(e.code!=='ENOENT')throw e}
  const bits=Buffer.alloc(Math.ceil(snapshot.planRecords.length/8));
  snapshot.planRecords.forEach((row,i)=>{if(!manifest.failures?.[row.id]&&(manifest.records[row.id]?.sourceHash===row.sourceHash||indexer.isMediaPolicyBlocked(manifest.policyBlocked?.[row.id],row.sourceHash,row.kind)))bits[i>>3]|=1<<(i%8)});
  plan={planned:true,warmBits:bits.toString('base64')};
}
console.log(JSON.stringify({...plan,publicationHash:'${hash}'}));
PLAN
exit 0
fi
node --env-file=/etc/yixianghui-knowledge.env --input-type=module <<'REFRESH'
if (${snapshot.refreshText !== false}) {
const response=await fetch('http://127.0.0.1:3210/admin/sync',{method:'POST',headers:{authorization:'Bearer '+process.env.KNOWLEDGE_ADMIN_TOKEN},signal:AbortSignal.timeout(900000)});
const result=await response.json();if(!response.ok)throw Error('Text refresh failed: '+response.status);console.log(JSON.stringify({text:result}));
}
REFRESH
if ${snapshot.textOnly === true ? 'true' : 'false'}; then
node <<'TEXT_RECEIPT'
console.log(JSON.stringify({textReconciliationComplete:true,publicationHash:'${hash}'}));
TEXT_RECEIPT
exit 0
fi
${Object.hasOwn(snapshot, 'preserveFeishuVideoTokens') ? `node --input-type=module <<'CHECK_PRESERVATION'
import * as indexer from './media-sync.mjs';
if (typeof indexer.planMediaRecords !== 'function') throw Error('Remote indexer lacks Feishu video preservation');
CHECK_PRESERVATION
` : ''}node --env-file=/etc/yixianghui-knowledge.env media-sync.mjs /var/lib/yixianghui-knowledge/media-snapshot.json --compact-receipt --video-cache-on-build-disk
`;
  const body = { location: "eastasia", properties: { source: { script },
    protectedParameters: parts.map((value, index) => ({ name: `MEDIA_PART_${index}`, value })),
    timeoutInSeconds: 1800, asyncExecution: false } };
  const statusArgs = ['rest', '--method', 'get', '--url', COMMAND_URL + '&$expand=instanceView', '-o', 'json'];
  let previous;
  for (let tries = 0; !previous; tries++) {
    try { previous = JSON.parse(command(statusArgs)); }
    catch (error) {
      if (tries >= 2 || !transientArm(error)) throw error;
      await wait(2000 * (tries + 1));
    }
  }
  const previousView = previous.properties?.instanceView;
  if (['Running', 'Pending'].includes(previousView?.executionState)) throw new Error('Remote media publication is already running; refusing to replace its command');
  const submittedAt = Date.now() - 2000;
  let submitError;
  try { command(["rest", "--method", "put", "--url", COMMAND_URL, "--body", "@/dev/stdin", "-o", "none"], JSON.stringify(body)); }
  catch (error) {
    if (!transientArm(error)) throw error;
    submitError = error;
    console.log(JSON.stringify({ mediaPublish: 'submit_ack_uncertain' }));
  }
  let pollErrors = 0;
  for (let attempt = 0; attempt < attempts; attempt++) {
    await wait(20_000);
    let result;
    try {
      result = JSON.parse(command(statusArgs));
      pollErrors = 0;
    } catch (error) {
      if (++pollErrors >= 3) throw error;
      console.log(JSON.stringify({ mediaPublish: 'status_read_retry', attempt: pollErrors }));
      continue; // A transient ARM read failure must not discard a running batch.
    }
    const view = result.properties.instanceView;
    // A timed-out PUT may already have reached Azure. Poll this exact command
    // instead of replaying the write or accepting its preceding receipt.
    const sameStart = submitError && (!view?.startTime || view.startTime === previousView?.startTime);
    const receipt = sameStart ? null : publicationResult(view, hash);
    if (receipt?.mediaReceiptTooLarge && (!view.startTime || Date.parse(view.startTime) >= submittedAt)
        && ['Succeeded', 'Failed'].includes(view.executionState)) {
      throw new Error('Remote media receipt exceeds the output limit; publication cannot be verified');
    }
    if (sameStart && attempt >= 5 && !['Running', 'Pending'].includes(view?.executionState)) throw submitError;
    if (view?.executionState === "Succeeded" && view.exitCode === 0) {
      if (!receipt || (view.startTime && Date.parse(view.startTime) < submittedAt)) continue;
      console.log(JSON.stringify({ published: !snapshot.planRecords, planned: !!snapshot.planRecords, records: snapshot.records.length, ...receipt }));
      return receipt;
    }
    if (snapshot.partial && !snapshot.replacement && receipt && Number.isSafeInteger(receipt.failures)
        && receipt.failures > 0 && view?.executionState === 'Failed' && view.exitCode === 1
        && (!view.startTime || Date.parse(view.startTime) >= submittedAt)) {
      console.log(JSON.stringify({ mediaPublish: 'batch_incomplete', failures: receipt.failures }));
      return receipt; // Only a current, hash-bound ingestion result can permit the next batch.
    }
    if (!sameStart && ["Failed", "Canceled", "TimedOut"].includes(view?.executionState)
        && (receipt || Date.parse(view.startTime) >= submittedAt)) throw new Error(`Media publish failed: ${view.executionState}; exit=${view.exitCode}; ` + safeDetail(view.error || view.executionMessage) + '; ' + safeDetail(view.output));
    if (attempt % 3 === 0) console.log(JSON.stringify({ mediaPublish: "running" }));
  }
  throw new Error('Media publish did not finish within the remote execution and status-polling deadline');
}

function receiptPolicyExclusions(receipt, records, retiredSourceIds) {
  if ((receipt?.policyBlocked === undefined || receipt.policyBlocked === 0) && receipt?.policyBits === undefined) return [];
  const bits = Buffer.from(typeof receipt?.policyBits === 'string' ? receipt.policyBits : '', 'base64');
  if (bits.toString('base64') !== receipt?.policyBits || bits.length !== Math.ceil(records.length / 8)
      || (records.length % 8 && bits.at(-1) >> (records.length % 8))) {
    throw new Error('Invalid media policy exclusion bitmap');
  }
  const retired = new Set(retiredSourceIds);
  const excluded = [];
  records.forEach((record, i) => {
    if (!(bits[i >> 3] & (1 << (i % 8)))) return;
    const id = 'media:' + record.id;
    if (retired.has(id) || !['image', 'video'].includes(recordIdentity(record).kind)) {
      throw new Error('Ineligible media in policy exclusions');
    }
    excluded.push(id);
  });
  if (receipt.policyBlocked !== excluded.length) throw new Error('Media policy exclusion count mismatch');
  return excluded;
}

export async function publishMedia(file, publish = publishSnapshot, { requirePreservation, requireDeferral } = {}) {
  const bytes = fs.readFileSync(file);
  const { preserveFeishuVideoTokens: preserve, deferMediaFailures, deferredMediaKeys, deferredMedia,
    mediaInventoryComplete, ...snapshot } = JSON.parse(bytes);
  const defer = deferMediaFailures === true;
  if ((requireDeferral !== undefined && requireDeferral !== defer)
      || (defer && (snapshot.replacement !== true || snapshot.partial !== false
        || !Array.isArray(deferredMediaKeys) || new Set(deferredMediaKeys).size !== deferredMediaKeys.length
        || deferredMediaKeys.some(key => typeof key !== 'string')))) {
    throw new Error('Invalid full replacement media deferral request');
  }
  if (requirePreservation !== undefined && requirePreservation !== (preserve !== undefined)) {
    throw new Error('Feishu video preservation requires the preservation-specific CLI mode and a matching snapshot');
  }
  if (!Array.isArray(snapshot.records) || new Set(snapshot.records.map((record) => record.id)).size !== snapshot.records.length) {
    throw new Error("Invalid or duplicate media records");
  }
  if (snapshot.replacement && (snapshot.partial || snapshot.failures?.length || !snapshot.records.length)) {
    throw new Error("Refuse replacement from an incomplete or empty media snapshot");
  }
  if (preserve !== undefined) {
    if (snapshot.replacement !== true || snapshot.partial !== false || !Array.isArray(preserve)
        || !preserve.length || preserve.length > 256 || new Set(preserve).size !== preserve.length
        || preserve.some(token => typeof token !== 'string' || !token.length || token.length > 128 || /[^A-Za-z0-9_-]/.test(token))) {
      throw new Error('Invalid Feishu video preservation request');
    }
    const tokens = new Set(preserve);
    if (snapshot.records.some(({ id }) => tokens.has(/^feishu:([A-Za-z0-9_-]{1,128}):video:(?:0|[1-9][0-9]*)$/.exec(id)?.[1]))) {
      throw new Error('Feishu video preservation overlaps submitted records');
    }
  }
  const warmIds = new Set();
  if (publish === publishSnapshot || preserve || defer) {
    // This is a workload estimate only: warm records are STILL ingested and the final
    // replacement rechecks every source hash and vector. No authority/cache shortcut.
    const plan = await publish({ version: 1, records: [], planRecords: snapshot.records.map(recordIdentity) });
    if (defer && plan?.supportsMediaDeferral !== true) {
      throw new Error('Remote indexer does not support media deferral; replacement withheld');
    }
    if (preserve && plan?.supportsFeishuVideoPreservation !== true) {
      throw new Error('Remote indexer does not support Feishu video preservation; replacement withheld');
    }
    const bits = Buffer.from(plan.warmBits, 'base64');
    if (!plan.planned || bits.length !== Math.ceil(snapshot.records.length / 8)) throw new Error('Invalid media workload plan');
    snapshot.records.forEach((record, i) => { if (bits[i >> 3] & (1 << (i % 8))) warmIds.add(record.id); });
  }
  const batches = publicationBatches(snapshot, warmIds);
  const batchRetiredSourceIds = [];
  const batchPolicyBlockedSourceIds = [];
  let failures = 0;
  const deferredRecordIds = [];
  const budget = Math.min(32, Math.max(1, Math.floor(snapshot.records.length / 100)));
  if (defer && deferredMediaKeys.length > budget) throw new Error('Exceeded media deferral budget');
  for (let index = 0; index < batches.length; index++) {
    const receipt = await publish({ ...snapshot, replacement: false, records: batches[index], partial: true,
      // These batches were grouped from a complete replacement snapshot, not
      // an ad-hoc partial publication that might omit sibling segments.
      releaseVerifiedVideoSources: snapshot.replacement === true && batches[index].some(row => row.media?.kind === 'video'),
      refreshText: index === 0 });
    failures += receipt?.failures ?? 0;
    if (defer && receipt?.failures) {
      const ids = receipt.failedRecords;
      const submitted = new Set(batches[index].map(row => row.id));
      if (!Array.isArray(ids) || ids.length !== receipt.failures || new Set(ids).size !== ids.length
          || ids.some(id => !submitted.has(id))) throw new Error('Invalid batch media failure receipt');
      deferredRecordIds.push(...ids);
    }
    if (!snapshot.replacement) {
      // Partial publication has no finalization receipt. The batch receipts
      // are the authority for which submitted records were already retired.
      const retired = receipt?.retiredSourceIds ?? [];
      const submitted = new Set(batches[index].map(row => 'media:' + row.id));
      if (!Array.isArray(retired) || (receipt?.retiredRecords ?? retired.length) !== retired.length
          || new Set(retired).size !== retired.length || retired.some(id => !submitted.has(id))) {
        throw new Error('Invalid batch retirement receipt');
      }
      batchRetiredSourceIds.push(...retired);
      batchPolicyBlockedSourceIds.push(...receiptPolicyExclusions(receipt, batches[index], retired));
    }
  }
  if (!defer && failures) throw new Error(`Media ingestion incomplete: ${failures} record(s) pending retry; replacement withheld`);
  if (defer && (deferredRecordIds.length + deferredMediaKeys.length > budget
      || deferredRecordIds.length >= snapshot.records.length)) throw new Error('Exceeded media deferral budget');
  deferredRecordIds.sort();
  // A separate finalization receipt includes identities and hashes from ALL
  // batches. Never infer full coverage from the last partial batch.
  let final;
  if (snapshot.replacement) final = await publish({ ...snapshot, records: [], partial: false, refreshText: false,
    replacementRecords: snapshot.records.map(recordIdentity),
    ...(preserve ? { preserveFeishuVideoTokens: preserve } : {}),
    ...(defer ? { deferredMediaKeys, deferredRecordIds } : {}) });
  if (defer) {
    const digest = crypto.createHash('sha256').update(JSON.stringify([deferredMediaKeys, deferredRecordIds])).digest('hex');
    if (final?.replacement !== true || final.failures !== 0 || final.deferredIdentitySha256 !== digest
        || !Array.isArray(final.deferredCounts) || final.deferredCounts.length !== deferredMediaKeys.length + deferredRecordIds.length
        || final.deferredCounts.some((n, i) => !Number.isSafeInteger(n) || n < 0 || (i >= deferredMediaKeys.length && n > 1))) {
      throw new Error('Missing or invalid media deferral receipt');
    }
  }
  if (preserve) {
    // Bind this precise set without returning all tokens through ARM's 4 KiB stdout.
    const tokenDigest = crypto.createHash('sha256').update(JSON.stringify([...preserve].sort())).digest('hex');
    if (final?.replacement !== true || final.failures !== 0
        || final.preservedFeishuVideoTokensSha256 !== tokenDigest || final.preservedFeishuVideoTokenCount !== preserve.length
        || !Number.isSafeInteger(final.preservedVideoRecords) || final.preservedVideoRecords < 0) {
      throw new Error('Missing or invalid Feishu video preservation receipt');
    }
  }
  if (publish === publishSnapshot && snapshot.replacement && final?.replacement !== true) throw new Error('Missing media replacement finalization receipt');
  const retired = snapshot.replacement ? final?.retiredSourceIds ?? [] : batchRetiredSourceIds;
  const policyBlockedSourceIds = snapshot.replacement
    ? receiptPolicyExclusions(final, snapshot.records, retired) : batchPolicyBlockedSourceIds;
  const result = { mediaPublicationComplete: true, snapshotSha256: crypto.createHash('sha256').update(bytes).digest('hex'),
    finalized: snapshot.replacement === true && final?.replacement === true,
    retiredSourceIds: [...retired, ...policyBlockedSourceIds], policyBlockedSourceIds,
    ...(defer ? { deferredMediaKeys, deferredRecordIds, deferredCounts: final.deferredCounts } : {}),
    ...(preserve ? { preservedFeishuVideoTokens: preserve, preservedVideoRecords: final.preservedVideoRecords } : {}) };
  return result;
}

export async function refreshDocuments(documents, publish = publishSnapshot) {
  if (!Array.isArray(documents) || !documents.length || documents.some(row =>
      !row.token || !row.title) || new Set(documents.map(row => row.token)).size !== documents.length) {
    throw new Error('Invalid authoritative document identities');
  }
  // Bind the ARM receipt to these exact expected identities. The caller must
  // additionally read back the public directory before accepting completion.
  // There can be two refreshes with identical expected document tokens: one
  // before archiving and one after. ARM treats an identical RunCommand PUT as
  // unchanged. Bind each refresh to a new command, never accept the last one.
  const result = await publish({ version: 1, records: [], textOnly: true, requestId: crypto.randomUUID(),
    expectedDocuments: documents.map(row => ({ token: row.token, title: row.title })) });
  if (result?.textReconciliationComplete !== true) throw new Error('Missing text reconciliation receipt');
  return result;
}

export async function retireDocumentMedia(slugs, publish = publishSnapshot) {
  if (!Array.isArray(slugs) || !slugs.length || slugs.length > 50 || new Set(slugs).size !== slugs.length
      || slugs.some(slug => typeof slug !== 'string' || !/^[a-z0-9][a-z0-9_-]{1,63}$/.test(slug))) {
    throw new Error('Invalid removed Yuque document slugs');
  }
  const result = await publish({ version: 1, createdAt: new Date().toISOString(), records: [],
    partial: true, refreshText: false, retireDocumentSlugs: [...slugs].sort() });
  if (result?.documentMediaRetirementComplete !== true || !Number.isSafeInteger(result.removedRecords)
      || !Number.isSafeInteger(result.checkedPoints) || result.removedRecords < 0
      || result.checkedPoints < result.removedRecords) throw new Error('Missing scoped media retirement receipt');
  return result;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  console.log(JSON.stringify(process.argv[2] === '--text-only'
    ? await refreshDocuments(JSON.parse(fs.readFileSync(0, 'utf8')))
    : process.argv[2] === '--retire-document-media'
      ? await retireDocumentMedia(JSON.parse(fs.readFileSync(0, 'utf8')))
      : process.argv[2] === '--preserve-feishu-videos'
        ? await publishMedia(process.argv[3], undefined, { requirePreservation: true })
        : process.argv[2] === '--defer-media-failures'
          ? await publishMedia(process.argv[3], undefined, { requireDeferral: true })
          : await publishMedia(process.argv[2], undefined, { requirePreservation: false, requireDeferral: false })));
}
