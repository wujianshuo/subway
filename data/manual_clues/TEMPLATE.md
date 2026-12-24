# 小红书人工摘录线索模板说明

文件：xiaohongshu_clues.csv（UTF-8，逗号分隔，表头必须与下面一致）

clue_id,found_date,station_guess,station_code,claim_type,summary,original_snippet,author_handle,note_url,published_date,collector,verify_priority,notes

## 字段与规则

clue_id 必填，自定义编号，建议 XHS-日期-序号（例 XHS-20261224-01），全局唯一。
found_date 必填，摘录日期 YYYY-MM-DD。
station_guess 必填，从内容推测的车站名，不确定写"不确定"。
station_code 选填，能对应 2 号线编号才填（GZ2-001 到 GZ2-024），否则留空。
claim_type 必填，CLAIM_TOILET_MISSING / CLAIM_LOCATION_WRONG / CLAIM_CLOSED / CLAIM_ROUTE_WRONG / CLAIM_ACCESSIBLE_INFO / CLAIM_MOTHER_BABY_INFO / OTHER。
summary 必填，一句中文概括，不超过 80 字。
original_snippet 选填，原文关键引用，最多 2 句且不超过 200 字符，禁止整段转载。
author_handle 必填，作者昵称（禁止记录 ID、头像、主页链接）。
note_url 必填，笔记链接。
published_date 选填，笔记发布日期。
collector 必填，摘录人姓名。
verify_priority 必填，HIGH / MEDIUM / LOW。
notes 选填。

## 禁止事项

不做自动抓取；不模拟登录；不破解签名；不使用第三方抓取 API。
不记录作者身份信息（除昵称）。
不摘录未成年人、医疗、住址等内容。
不整段转载原文，snippet 最多 2 句。
不凭记忆填数据，每条线索当天摘录当天入库。

## 导入

    python -m crawler.import_xhs_clues --dry-run
    python -m crawler.import_xhs_clues --apply
