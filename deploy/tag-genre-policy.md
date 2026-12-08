# 分类策略（2026-12-08 最终）

## 决定：不再使用「类型 / genres」

试过按剧情/关系分类型，但：
- 三个源站自己的分类就是混着的（wnacg 全是形式、pica 把 IP 也塞进分类、jm 主题块里也混人妻/偽娘/全彩）；
- 我们二次归类怎么分都有边界问题（属性 vs 类型、格式 vs 类型），
  维护成本高于收益。

所以：**全部作为标签（tags）**，`series_metadata_genre` 清空，不再写入。

## 现在只有一层

| 维度 | 位置 | 说明 |
|---|---|---|
| 标签 | `series_metadata_tag` | 1,629,894 行 / 55,781 个词 |
| 语言 | `series_metadata.language` | zh / ja / ko / ru / en / th / ar |
| 形式 | 仍在标签里 | 全彩、短篇、同人、3D、Cosplay… |
| 作品/IP、角色、画师、社团 | 标签 | 东方、蔚蓝档案、博丽灵梦… |

标签筛选按词搜即可；不再有「题材」这一层。

## 作废的脚本

- `deploy/sql/genres-extend-plot.sql`
- `deploy/sql/genres-extend-attribute.sql`
- `deploy/sql/genres-remove-paoyou.sql`
- 以上仅历史参考，**不要再跑**。

## 类型词并入标签（2026-12-08）

genres 清空后，把原类型映射（`genres-extend-plot.sql` + `genres-extend-attribute.sql`
里的 68 对 tag→type）反向写成标签：

- 有「强奸」的书补 `强暴` 标签；有「堕落」的补 `恶堕`；有「剧情向」的补 `剧情`…
- `series_metadata_tag` 1,629,894 → **1,636,501** 行 / 55,779 词
- 现在类型只以标签形态存在，不再有独立的类型字段

脚本：`deploy/sql/types-to-tags.sql`
