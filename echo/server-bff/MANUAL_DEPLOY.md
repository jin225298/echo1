# BFF 手动部署到 kangracknerd

## 本次更新内容

- 新增火山引擎大模型流式语音识别（替代讯飞作为默认 ASR）
- 优化手语语序转换提示词（支持更复杂的乱序）
- 新增 `/api/v1/optimize/multi` 多输出变体接口
- ASR 支持通过 `provider` 参数切换提供商

## 1. 配置 .env 文件

在上传之前，先在本地编辑 `.env` 文件（如果服务器上已有 `.env`，需要新增火山引擎配置）：

```bash
cd ~/qoder/echo/server-bff

# 在现有 .env 中追加以下配置（如果是新部署则拷贝 .env.example）
# cp .env.example .env

# 必须配置的火山引擎参数：
# VOLCENGINE_APP_KEY=你的火山引擎APP_ID
# VOLCENGINE_ACCESS_KEY=2a9b8675-84a5-48ea-9570-15ecfb05db51
# ASR_DEFAULT_PROVIDER=volcengine
```

> **火山引擎 Access Key**: `2a9b8675-84a5-48ea-9570-15ecfb05db51`（已提供）
> **火山引擎 App Key**: 需要在[火山引擎控制台](https://console.volcengine.com/speech/app)获取 APP ID

## 2. 本地上传（新终端执行）

```bash
cd ~/qoder/echo/server-bff

# 上传 jar、Docker 配置和环境变量
scp build/libs/server-bff-all.jar Dockerfile docker-compose.yml .env kangracknerd:/tmp/
```

## 3. 在服务器上部署（SSH 到 kangracknerd 后执行）

```bash
# 准备目录
mkdir -p /root/bff/build/libs
cp /tmp/server-bff-all.jar /root/bff/build/libs/
cp /tmp/Dockerfile /tmp/docker-compose.yml /tmp/.env /root/bff/
cd /root/bff

# 安装 Docker（若未安装）
which docker || curl -fsSL https://get.docker.com | sh

# 停止旧容器并重新构建
docker compose down
docker compose up -d --build

# 等待 30 秒后验证
sleep 30

# 验证服务是否正常
curl -s http://localhost:8080/api/v1/user/register \
  -H 'Content-Type: application/json' \
  -d '{"device_id":"test-deploy"}'

# 查看日志确认火山引擎是否启用
docker compose logs bff | grep -i "volcengine\|ASR\|provider"
```

## 4. 验证 ASR 功能

部署完成后，可以通过 WebSocket 测试 ASR：

```bash
# 在服务器上检查端口
ss -tlnp | grep 8081

# 检查容器状态
docker compose ps
```

## 5. 手机 APK 配置

客户端默认地址为 `http://198.12.71.161:8081`。
APK 中已内置火山引擎作为默认 ASR 提供商，部署 BFF 后即可使用。

## 6. 回滚

如需回滚到旧版本：
```bash
cd /root/bff
docker compose down
# 替换为旧的 jar
docker compose up -d
```
