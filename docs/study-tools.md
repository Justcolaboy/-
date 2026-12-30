# 课堂学习助手 · 学习工具接口

沿用现有网关的 POST /api/notes/organize、团队会话、计数与到期策略。旧版的 outline、course 流式整理与 proofread、web 请求保留。新增任务返回完整 JSON。请在安装新版客户端前先部署匹配的网关版本，否则旧网关会拒绝新增任务。

## 发送范围

讲解、原创练习、知识框架仅接受用户选中的文字。blocks 为 ref 与 text 对象数组，ref 为 1 至 300 的不重复整数，正文总长度不超过 24000 字符。客户端维护本次 ref 到笔记块或课件页的对应关系。AI 输出每项都需要 1 到 3 条 evidence，quote 必须是对应来源中 3 至 180 字的连续原文。逐字匹配只证明来源中存在该引文，无法保证模型的解释或答案一定正确。

| kind | 输入 | 返回 |
| --- | --- | --- |
| explain | options.mode 取 plain、example、derive、worked、ask。ask 需 question，最多 500 字 | text、evidence |
| quiz | options.type 取 single、multiple、boolean、blank、short、calculation。count 为字符串 1 到 5，difficulty 取 easy、normal、hard，可加 topic | questions 数组，包含题干、选项、答案、解析、考点和引文 |
| framework | options.scope 取 course 或 chapter | nodes 数组，最多 20 项。id 从 1 递增，parent 为 0 或之前的 id，附 title、text 和 evidence |
| exam | 无 options。仅一个 ref 为 1 的 block，内容为用户确认的单行检索词及可选年份，最多 80 字 | supplements，保留百炼检索元数据中可对应的 HTTPS 来源 |

公开试题检索需要支持检索来源的百炼接口。搜索结果为待核验的公开网页线索，练习由模型另行生成。请勿把模拟题标成历年真题。

## 本地验证

在项目根目录运行 python -m unittest server.test_study_tools 验证请求和响应契约。测试使用合成内容与模拟上游，无需生产密钥。部署包由 tools/build-fc-bundle.py 生成，需包含 study_tools.py。更新时保留现有函数环境变量、权限、触发器和配额。

上线前先在隔离环境验证团队会话、邀请授权、各任务的真实模型返回格式、超时和检索来源可达性，再复测旧版流式摘要及学习圈。不要将测试密钥放入 APK。
