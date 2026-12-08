# 形式分类标准（可多值：一本书可以同时属于多个形式）

## 标准值（9 个）

| 标准值 | 含义 |
|---|---|
| 同人志 | 同人社团发行的本子 |
| 单行本 | 商业出版的单行本 |
| 杂志短篇 | 杂志连载/短篇合集 |
| 韩漫 | 韩国条漫/漫画（含 WEBTOON） |
| 欧美漫画 | English Manga / 欧美漫画 |
| Cosplay写真 | Cosplay、写真集 |
| 3D | 3D 渲染作品 |
| CG画集 | CG 集、画集、AI 图集 |
| 其他形式 | 无法归类 |

语言不在形式里（另有 `language` 字段：zh/ja/ko/ru/en/th/ar）。

## 标签写法

`形式:<标准值>`，例如 `形式:同人志`、`形式:单行本`。

- **不是单值**：一本书可以有多个形式标签（例如 同人志 + 3D、单行本 + Cosplay），
  源站给的分类、合集本、跨形式作品都按实际情况叠加；
- 加前缀是为了唯一可识别、不和普通标签（同人/短篇）混淆，筛选一搜 `形式:` 全出来。

## 三源映射

| 源值 | 标准值 |
|---|---|
| wnacg 同人誌 | 同人志 |
| wnacg 單行本 | 单行本 |
| wnacg 雜誌&短篇 | 杂志短篇 |
| wnacg 寫真&Cosplay | Cosplay写真 |
| wnacg 韓漫 | 韩漫 |
| wnacg 3D&漫畫 | 3D |
| wnacg AI圖集 | CG画集 |
| wnacg CG畫集 | CG画集 |
| jm 同人 | 同人志 |
| jm 單本 | 单行本 |
| jm 短篇 | 杂志短篇 |
| jm 其他類 | 其他形式 |
| jm 韓漫 | 韩漫 |
| jm English Manga | 欧美漫画 |
| jm Cosplay | Cosplay写真 |
| jm 3D | 3D |
| pica 單行本 | 单行本 |
| pica 歐美 | 欧美漫画 |
| pica WEBTOON | 韩漫 |
| pica Cosplay | Cosplay写真 |

## 以后新增的书怎么套用

```bash
# 1) 建任务（幂等）
psql -c "insert into form_crawl(site, work_id) select site, work_id from comic_meta.work where site='wnacg' on conflict do nothing"

# 2) 抓源站分类（12~16 并发，可断点续跑）
python3 deploy/tools/crawl-source-forms.py wnacg 16

# 3) 等抓完，写给 series_metadata_tag（形式: 前缀）
python3 deploy/tools/apply-form-tags.py wnacg
```

jm 需要 Komga 版本包含 detail 的 `category` 字段（本库已加）。
pica 的分类在入库时已并入普通标签，可按需补成 `形式:` 标签。

## 2026-12-08 实施结果

| 源 | 结果 |
|---|---|
| wnacg | ✅ 161,628 本已写 `形式:` 标签（同人志 111,732 / 杂志短篇 33,389 / 单行本 13,035 / CG画集 2,463 / 其他形式 926 / 3D 277 / 韩漫 42） |
| wnacg 语言 | ✅ 按分类后缀修正：zh 293,840、ja 41,348（3.7 万本由「误判日文」改回汉化） |
| jm | ⚠️ 只映射 489 本，其余 4 万跳过。原因：`/album` 详情无 category；分类列表不能翻页（page→500）；搜索按标题命中率 ~25%、日文名查询 500；总量封顶 1 万。**jm 无可靠按 ID 取分类的路径**，已放弃 |
| pica | 分类已作为普通标签入库，未转 `形式:` |

失败兜底：`form_crawl` 表保留全部任务状态，wnacg 1,181 条 failed 可随时重跑。
