# comic_meta 标签归一化（2026-12-08）

Komga 侧 series_metadata_tag 洗完后，统一样式元数据 comic_meta 仍是旧值：
- OpenCC 繁简、全角/半角、外层括号、大小写、萌娘同义词都没合

处理结果：
- tag 行 154,863 → 146,413（新建 844 个同义词目标）
- work_tag 1,656,875 → 1,639,185
- 去重名 135,797 → 128,867

回滚依据：`comic_meta.backup_tag_merges_20261208`（tag_id/site/old_name/new_name）

脚本：
- `deploy/tools/meta-tag-normalize.py`（生成映射，需要 opencc + moegirl_full.json）
- `deploy/tools/meta-tag-normalize-sql.py`（映射 → SQL）
