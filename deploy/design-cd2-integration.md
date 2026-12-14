# CD2（CloudDrive2）API 集成

> 2026-12-12 · 把 CD2 的 gRPC-web 能力封装进 Komga，前后端统一调用

## 背景

CD2 没有 REST API，只有 protobuf-over-HTTP（gRPC-web）。它的官方资料：

- 开发者指南：https://www.clouddrive2.com/api/CloudDrive2_gRPC_API_Guide.html
- 官方 proto：https://www.clouddrive2.com/api/clouddrive.proto

调用格式：

```
POST http://<host>:19798/clouddrive.CloudDriveFileSrv/<Method>
Authorization: Bearer <api_tokens.json 里的 token>
Content-Type: application/grpc-web+proto
Body:   [0x00][4字节大端长度][protobuf]
返回:   [0x00][长度][protobuf] + trailer（grpc-status）
```

token 权限里必须勾上「修改传输任务 / 修改云 API / 修改系统设置」。

## 已实现的接口（Komga 侧）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/download/native/cd2/uploads` | 上传队列概览（数量/字节/速度/明细） |
| POST | `/api/v1/download/native/cd2/uploads/pause` | 暂停全部上传 |
| POST | `/api/v1/download/native/cd2/uploads/resume` | 恢复全部上传 |
| GET | `/api/v1/download/native/cd2/config` | 读云 API 配置（上传线程/下载线程） |
| POST | `/api/v1/download/native/cd2/config?uploadThreads=N` | 改上传线程，其余字段原样保留 |

实现要点：

- `Cd2Client.kt`：极简 protobuf 编解码 + gRPC-web 传输；
- 改配置用**原位替换 varint**（只动字段 11），不重新编码整个消息——重新编码会被服务端忽略（实测）；
- token 从挂载的 `/data/cd2/api_tokens.json` 读取（compose 只读挂载）；
- 容器内访问 CD2 走容器名 `http://clouddrive2:19798`（同一 bridge 网络），不能用 127.0.0.1。

## 前端入口

「运行参数」页新增 **CD2 上传控制** 卡片：

- 上传线程滑杆（1–8），松手即写入；
- 队列数量与速度；
- 暂停 / 恢复全部上传按钮。

## 相关字段（CloudAPIConfig）

```protobuf
message CloudAPIConfig {
  uint32 maxDownloadThreads = 1;
  uint64 minReadLengthKB = 2;
  uint64 maxReadLengthKB = 3;
  uint64 defaultReadLengthKB = 4;
  uint64 maxBufferPoolSizeMB = 5;
  double maxQueriesPerSecond = 6;
  optional uint32 maxUploadThreads = 11;   // ← 上传线程
  ...
}
message SetCloudAPIConfigRequest {
  string cloudName = 1;   // "115open"
  string userName = 2;    // 账号 id
  CloudAPIConfig config = 3;
}
```

## 与 mx 上传看门狗的关系

mx 上的 `uploader.py` 也直连 CD2 API，做两件事：

1. 把 staging 文件推进 CD2 挂载，任务消失后删本地；
2. 115 故障（2 分钟错误 ≥ 40 次）时自动暂停全部上传，15 分钟后错误回落再恢复。

Komga 侧的接口主要用于**人工控制**和**状态展示**，两者互不阻塞。

## 实测

```
GET  /cd2/config                 → maxUploadThreads=4
POST /cd2/config?uploadThreads=6 → 6
POST /cd2/config?uploadThreads=4 → 4
GET  /cd2/uploads                → totalCount=0
```

配置写入已验证落到 `cloudapidata.json`，其它字段未变。
