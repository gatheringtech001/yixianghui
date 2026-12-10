# 逸享荟知识库接口

## 完整文档目录

`GET https://gatheringtech.com/knowledge/documents?limit=100&cursor=...`

使用已有查询令牌（Bearer `KNOWLEDGE_API_TOKEN`），只读已完成索引的文档清单，不调用搜索或模型，不按素材是否存在过滤。
返回 `items`（`id`、`title`、`sourceId`、`sourceType`、`sourceUrl`、`updatedAt`）、完整 `total`、`snapshot` 和 `nextCursor`。
`limit` 范围 1–200，默认 100；首次省略 cursor，继续请求至 nextCursor 为 null。分页中目录改变返回 409，客户端应重新加载，不能把已收集的部分结果当成完整目录。
此目录是知识库已索引文档，不等同于业务商品或可售房态。

## 读取已选文档完整正文

`GET https://gatheringtech.com/knowledge/documents?id=<目录中的文档ID>`

沿用查询令牌。仅允许读取目录中存在的精确 ID，从飞书读取完整原文，保持原文顺序；不调用向量搜索、候选排序或摘要模型。
返回 `complete: true` 和 `document`（`id`、`sourceId`、`sourceType`、`title`、`sourceUrl`、`updatedAt`、`text`）。`updatedAt` 为目录索引时间，正文为本次源站读取结果及（若有）独立维护的已上架报价区。
未授权返回 401，非 GET 返回 405，非法 ID 返回 400，目录中无此文档返回 404；源站失败或正文为空返回 503，不以相似文档或搜索片段替代。

### 逸享荟已上架住宿报价（本地管理，公网只读）

精确正文在原文开头（若存在 YAML 头则在其后）合成一个带
`YXH_PUBLISHED_QUOTES_START/END` 标记的住宿价目表；没有有效报价则保留原文。
`quoteProjection: 1` 表示服务器已启用此投影，不表示该文档一定包含报价。
原始飞书正文、原始链接、目录和已有 Qdrant 文字/媒体索引不改变；`/ask` 和 `/search`
仍按原索引查找，不保证包含此投影。价目表是上架基础报价，不等于实时可订库存，
日期、入住人数、适用条件和调整额以下单核对为准。

```sh
node --env-file=<受保护查询凭据文件> knowledge-service/sync-published-quotes.mjs --dry-run --all
node --env-file=<受保护配置文件> knowledge-service/sync-published-quotes.mjs --apply --goods-id 32
```

选择器三选一：`--all`、`--goods-id ID`、`--title TITLE`（精确归一化商品/文档标题）。
`--dry-run` 只发 GET；`--apply` 只能在运行服务的可信主机、使用受限服务身份执行；
不存在公网写接口。默认状态文件 `/var/lib/yixianghui-knowledge/published-quotes.json`，
可在 CLI 与服务中统一设置绝对路径 `KNOWLEDGE_QUOTE_STATE_FILE`，不要指向原文或媒体文件。
单基地 `--apply --goods-id ID --clear` 只清除现有报价区；不会删除文档。
写入前检查投影、精确 ID/标题及原文，取本地独占锁，再原子替换独立状态文件，
随后通过同一线上 GET 逐文档核对生成块和原文。回读错误意味着提交状态待核，
不要盲目重试或恢复媒体。如独占锁因进程异常遗留，先确认没有在跑的报价写入再人工恢复。

语雀周更照常更新飞书/索引，不读写这份报价状态。商品周更确认上架成功后在可信服务端调用
同一 CLI；新建/迁移文档的绑定可通过完整目录同步成功后的同一命令补齐。
遇到同名或一对多，或原文已经含保留标记，先纠正来源，不做猜测写入。
全量更新不会仅因缺席商品列表就清除报价：还须通过商品详情确认下架或不再是旅居商品；
无法从详情确认时停止，不更改状态文件。

## 完整媒体目录与视觉标签

`GET https://gatheringtech.com/knowledge/documents?type=media&kind=video&limit=200&cursor=...`

沿用查询令牌，返回 `items`、精确 `total` 和 `nextCursor`，不受搜索前十条限制；`kind` 可为 `video`、`image` 或省略。只返回内部可读且未退役、非孤立、未下架的索引。客户端读取所有分页并核对总数；目录数量变化时重新加载。

媒体条目保留 `sourceId`、`sourceUrl`、原始 `media.fileToken` 和 `startSeconds/endSeconds`。已标注条目包含 `media.tags`、`media.visualLabels`（物体、环境、动作、属性、光线、运镜）及 `evidenceVersion`；`visualRole=document` 表示图表/截图等文档图，不应当作实景照片。标签来自已有抽帧观察，覆盖范围受原始采样约束，不推断未观察到的内容。

后台 `enrich-media-tags.mjs --apply --limit=0` 对未标注条目增量处理：先保留原索引与向量备份，校验标签的逐条视觉证据，重建向量，写入后按原ID回读。标签证据存于 `/var/lib/yixianghui-knowledge/visual-tags/`；后续 `media-sync` 会保留来源内容未变化的标注，来源变化时不会复用过期标签。

## 外部素材索引写入（不上传原文件）

`PUT https://gatheringtech.com/knowledge/assets/{source}/{id}`

使用独立的写入令牌：`Authorization: Bearer <KNOWLEDGE_WRITE_TOKEN>`。现有查询令牌不能写入；每个来源的令牌只能写入/回读自己的 `source`。初始来源为 `external-materials`。

接口同步完成索引：首次写入返回 `201 / created`，更新返回 `200 / updated`，相同记录重试返回 `200 / unchanged`。相同 `source + id` 只占一个索引点。只改链接、访问方式等元数据不重复向量化；更新描述/标题/标签才重新生成向量。
不同来源或不同ID即使原件哈希相同，也分别保留，不自动合并来源或更新权。

```bash
curl --fail-with-body --max-time 160 --request PUT \
  "https://gatheringtech.com/knowledge/assets/$KNOWLEDGE_WRITE_SOURCE/room-001" \
  -H "Authorization: Bearer $KNOWLEDGE_WRITE_TOKEN" \
  -H 'Content-Type: application/json' \
  --data '{
    "kind": "image",
    "title": "基地双床客房照片",
    "content": "客房内有两张床，窗外可见花园。用于核对房型与窗外环境。",
    "url": "https://your-storage.example/materials/room-001.jpg",
    "tags": ["客房", "双床", "花园"],
    "updatedAt": "2026-09-06T00:00:00+08:00",
    "media": {"access": "restricted"}
  }'
```

示例原件地址必须替换，`updatedAt` 使用素材索引的真实版本时间。令牌与来源名保存在本机受保护的连接文件中，不应粘进前端代码或Git。

| 字段 | 约束 |
| --- | --- |
| `source`（路径） | 小写字母开头，2–48位字母/数字/下划线/连字符；必须属于此写入令牌 |
| `id`（路径） | 1–128位字母/数字/点/下划线/连字符，字母或数字开头；稳定不变，视频片段可用 `video-001-segment-030` |
| `kind` | 必填：`text`、`image`、`video`、`pdf` |
| `title` / `content` | 必填，标题最多200字符、描述最多2700字符；标题、描述、标签组成的检索文本合计最多3000字符 |
| `url` | 必填，稳定HTTPS原件或来源地址，最多2048字符；禁止嵌入密码、密钥或临时签名 |
| `tags` | 可选，最多20个，每个最多40字符；自动去重、排序 |
| `updatedAt` | 必填，带时区的ISO时间；更新必须晚于现有版本，不接受超前5分钟以上的时间 |
| `checksum` | 可选，调用方提供的原件SHA-256；服务不读取原件核验此哈希 |
| `base` | 可选，`{"id":"travel-base:123","name":"基地名称"}`；保留调用方提供的关联基地标识和名称，并加入检索，不修改业务基地表或猜测关联 |
| `media.access` | 默认`restricted`，只提供来源链接；确实公开的HTTPS图片/视频直链可设`public`，由浏览器直接加载 |
| `media.fileToken` | 可选，已配置飞书租户的文件标识；文档图片使用docx来源地址，独立文件使用与token对应的file来源地址 |
| `media.startSeconds` / `endSeconds` | 视频片段可选，需成对提供，0≤起点<终点≤864000秒 |
| `media.page` | PDF可选，正整数页码 |

不接收文件、Base64、任意扩展字段，也不自动抓网页或执行图片识别、视频转写。请由素材采集工具提交可搜索的描述、OCR/转写摘要；长内容按片段ID拆开提交，接口不会静默截断。

回读单条索引：`GET /knowledge/assets/{source}/{id}`，使用同一来源的写入令牌，返回规范化的 `asset`、`pointId` 和 `indexedAt`。目前不开放批量删除或DELETE接口。

写入后直接使用已有 `/knowledge/search`、`/knowledge/ask` 查询；结果中的 `asset` 包含来源、素材ID、标签及版本信息。外部索引采用独立 `external_asset` 类型，不冒充语雀来源，也不会被语雀/飞书定时同步或商品同步覆盖。

注意：索引成功只证明提交的文本与元数据已入库，不证明原件链接可访问或内容真实。公开链接预览会连接原件所在站点；私有链接不会由服务器任意下载或携带你的其他凭据访问。已接入的飞书预览继续使用原有保护。

写入错误：`400` 参数/JSON错误，`401` 写令牌错误或来源不匹配，`404` 索引不存在，`409 stale_revision` 版本冲突，`409 write_in_progress` 同一素材正在写入，`413` 请求超过32 KiB，`415` 非JSON文件上传，`429` 写入限流（每来源每分钟60次、进程最多4条并发），`502` 依赖失败或写入结果未确认。
网络中断、`write_in_progress` 或依赖故障后，使用**原来的ID、内容和版本时间**重试；不要为重试生成新ID。版本冲突需要先回读核实，不能盲目刷新时间覆盖。

服务端 `KNOWLEDGE_INGEST_TOKENS` 为“来源→独立密钥”的JSON配置，密钥不能与查询/管理令牌重复。新增其他工具来源时由管理员配置新来源及专属密钥；运行模式保持单个PM2实例，由进程内并发保护串行化同一素材写入。

## 网页测试入口

`https://gatheringtech.com/knowledge/console/` 提供单轮问答、仅检索、引用原文、媒体时间段和原始 JSON 检查。
使用现有 `KNOWLEDGE_API_TOKEN` 登录；登录后换取有效期 8 小时的 HttpOnly / Secure / SameSite=Strict 会话，网页不将令牌保存到 localStorage 或 sessionStorage。
Azure 和 Qdrant 密钥只在服务端。服务重启会使网页会话失效；原有 Bearer API 不受影响。
页面不存储会话历史、不更改业务数据。引用和商品信息来自同步快照，不代表实时价格、库存或媒体回填已全部完成。

已登录测试者可以直接预览命中的飞书原图、播放原视频并跳转引用时间段。网页查询返回 `media.previewUrl`，仅对获得该结果的登录会话有效；图片上限 20 MiB、视频上限 1 GiB，最多保留最近 100 个媒体预览。浏览器可使用 Range 读取视频，媒体不写入服务器磁盘。退出登录、服务重启或预览淘汰后需重新查询。
原件由服务端使用已有飞书应用读取权限转发，不向浏览器下发飞书令牌，也不接受任意 URL/fileToken 下载请求。权限不足、损坏文件、外链素材或浏览器不支持的视频格式会明确显示预览不可用，仍可打开原来源。原有 Bearer `/ask`、`/search` 不产生浏览器会话预览地址。

## 合并问答

`POST https://gatheringtech.com/knowledge/ask`

请求头：`Authorization: Bearer <知识库查询令牌>`、`Content-Type: application/json`。
令牌与原 `/knowledge/search` 相同，不是 Azure 模型密钥。应由调用工具的服务端保管。

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| question | 是 | 字符串，去除首尾空白后 2–500 字符 |
| maxSources | 否 | 引用来源上限，整数 1–10，默认 5；不是检索候选数 |

```bash
curl --fail-with-body --max-time 80 \
  https://gatheringtech.com/knowledge/ask \
  -H "Authorization: Bearer $KNOWLEDGE_API_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"question":"白拇指玉米的规格和价格是什么？","maxSources":3}'
```

响应字段：

- `answer`：中文答案，引用标记形如 `[S1]`。
- `grounded`：`true` 表示模型选择了支持答案的原文；`false` 表示资料不足，此时 `sources` 为空。不是经过独立事实审核的置信度。
- `sources`：实际引用的来源，含 `id`、`title`、`url`、`quote`（程序从索引直接取出的原文片段，不由模型抄写）、`sourceId`；商品来源还包含 `entityId`、`entityTable`、`productStatus`、`snapshotAt`。
- `sources[].evidence`：1–4个支持答案的原文片段，每段2–350字符。服务端预先给来源片段编号，模型仅选择编号，程序直接提取原文，拒绝不存在或重复的编号，不让模型抄写证据。正文中的URL查询参数在进入模型和引用输出前移除，原件访问以结构化媒体信息为准。
- `model`：使用的 Luna 部署名；没有检索候选、不调用模型时可缺省。
- `retrievedCount`：召回候选数，当前最多 30。
- `usage.inputTokens`、`usage.outputTokens`：这次 Luna 调用的 token 用量，不包含 embedding 用量；无模型调用时省略。

服务执行问题 embedding、Qdrant 混合召回，再由**一次 Luna 调用完成资料筛选和回答**，不会额外调用独立 rerank。明确编号基地会依据已索引文档目录分别检索，多对象和混合媒体查询按对象/类型均衡合并，最多送入30个候选。单次最多比较4个已识别的编号基地，超过返回400。
模型从统一的来源列表及编号片段中选择证据，再输出与来源列表下标绑定的段落；回答中的 `[S1]` 等标记由程序生成，不由模型自由拼写。未知下标、无效片段或超出引用预算仍显式失败。公共响应仍为 `answer` 字符串和 `sources` 数组，调用方不需要处理内部段落结构。
`retrievalCoverage` 返回各对象/媒体类型本次候选数，`exhaustive=false` 表示不是全库盘点，不能用它推断资料或素材的总量。
对识别出的明确天数/年龄边界，如果相邻条款“以内/以上”或年龄段存在交叠，程序直接并列原文并说明不能确定，`reason=ambiguous_policy_boundary`；不调用模型选择收费或退改标准。宠物政策未检索到时返回 `grounded=false`、`reason=pet_policy_not_retrieved`，不以日常保洁费替代。此类程序回答无Luna用量字段。
这些校验不能自动证明所有语义推断都正确，重要业务结论仍需核实；源文里的边界及价格冲突没有被自动改写。
图片、照片、原图或视频查询会按对应 `media.kind` 过滤混合召回，两种媒体同时出现时检索两者。正文中的图片文件名不会作为媒体命中。识别到候选标题中的明确编号基地（如弥勒二号、普洱一号）时，问答仅将对应对象送入模型；比较多个明确基地时保留多个对象。没有合适媒体时明确拒答，不退回普通文档冒充原图。`evidence` 原文提取也不等于语义事实审核，来源中的营销医疗说法不能当成医学结论。
价格、库存、上下架状态来自同步快照，不能作为实时下单承诺。接口当前为单轮问答，不接收会话历史。

### 重复回归测试

`node --env-file=<私有连接文件> knowledge-service/evaluate.mjs 2 <本地结果.json>`

运行16个固定场景、每场景重复2轮，仅调用读取型问答接口，不写入知识库。覆盖价格、取消政策、原文冲突、已知图片、缺失图片、视频时间段、医疗营销、实时房态、未知基地、指令注入和指代不明的追问。接口没有会话记忆，追问必须补全对象名称；不能从上次请求隐式获取上下文。结果记录答案、引用、耗时和规则检查；规则通过率不是准确率，必须独立对照来源评审。遇429停止，不自动重复计费请求。

## 仅检索资料

`POST https://gatheringtech.com/knowledge/search`

请求：`{"question":"昆明有哪些旅居基地？","limit":5}`，`limit` 为 1–10，默认 8。
返回 Luna 排序后的资料片段，不生成答案；按 `results[].rank` 使用，`score=null`，`retrievalScore` 为原始召回分数。

## 错误与工具配置

- `400`：问答请求 JSON 或参数无效。
- `401`：查询令牌缺失或错误。
- `403`：问答/检索接口使用了 POST 以外的方法，或访问了未开放的操作；素材索引接口仅开放 GET/PUT。
- `404`：路径不存在；同步管理接口不开放公网。
- `413`：请求超过公网 64 KiB 限制。
- `429`：上游配额限流；遵守 `Retry-After` 和 `retryAfterSeconds`，不要立即无限重试。
- `502`：Luna 请求失败、输出不完整或引用校验失败；没有静默回退别的模型。
- `500`：其他依赖或服务错误。

在 n8n/Dify 等工具中使用 HTTP 请求节点：POST、上述 URL、Bearer Auth（查询令牌）、JSON 请求体；读取 `answer` 作为回复并展示 `sources`。无需给这些工具 Azure 或 Qdrant 管理密钥。

本机连接文件位于 `/Users/kevin/.codex/yixianghui/connections/gatheringtech-knowledge.env`，权限 600，包含 `KNOWLEDGE_API_TOKEN` 与接口地址。此文件不进入 Git。复制到其他机器时同样限制读取权限。

## 图片、视频与 PDF 来源

多媒体索引使用可观察画面描述、OCR 和视频自动转写形成文字向量；不是图像相似度向量。原件保留在各自的数据源，查询使用原有 `/search` 与 `/ask`。

- `/search` 的 `results[].media`、`/ask` 的 `sources[].media` 包含媒体元数据。
- `media.kind` 为 `image`、`video` 或 `pdf`；`fileToken` 是飞书文件标识，不是访问密钥。
- 语雀原文视频不上传到飞书。`media.sourceMode` 为 `yuque_article` 时，没有 `fileToken` 或视频文件直链；返回的来源地址是语雀原文，可检索、回原文查看，不支持库内预览或混剪。
- 视频返回 `startSeconds`、`endSeconds`；当前每 10 秒取关键帧并补片尾，按 30 秒区间索引，可能遗漏短暂画面。自动语音转写可能有识别误差。
- PDF 返回 `page`。目录素材保留 `folderPath`，不通过相似文件名推断其属于某个基地。
- 若提供 `media.url`，它是原媒体或飞书文件链接，源站权限与有效期仍适用；`sourceUrl`/`url` 保留可回查的来源。
- 首轮回填或源站失败时，已完成的记录可用，但不能据此认为媒体全量已经完成；以同步任务覆盖报告和失败清单为准。
