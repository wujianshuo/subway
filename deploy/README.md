# ������

���������������������

## ��

| �� | �� |
|---|---|
| docker-compose.yml | �����MySQL + �� + Nginx�MySQL ������� |
| docker-compose.dev.yml | ������ 3307 ����������� IDE �� |
| .env.example | ����������� .env ����.env ��� |
| backend.Dockerfile | �����Maven �� + Temurin 11 �� |
| frontend.Dockerfile | �����Node 20 �� + Nginx ������ |
| nginx/metro2.conf | HTTPS����������������������� |
| gen-self-signed.sh | �������������� |

## ����

����������

    docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.dev.yml --env-file deploy/.env up -d mysql

���������

    docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d --build

���������������

    docker compose -f deploy/docker-compose.yml --env-file deploy/.env config --quiet

## �������

������� ports ��� mysql��� expose: 3306�
����������������������������
���������������� -f deploy/docker-compose.dev.yml�
������������������

## ���������

�������� backend/src/main/resources/db/migration/�������� Flyway ���
���� database/init��������� ../docs/16-V0.5-�������.md�

## HTTPS

nginx/metro2.conf ������ deploy/nginx/certs/{fullchain.pem,privkey.pem}�
������������������ bash deploy/gen-self-signed.sh �������
����� web ��������������������� HTTPS �����������
��������� HTTP ������� nginx ������� 80 �� server ��
�������� ADMIN_COOKIE_SECURE �� false ��������
## Windows 一键部署（推荐新手使用）

仓库根目录的 `install.bat` 会自动完成：检查/启动 Docker Desktop → 生成 `deploy/.env`（随机数据库口令）→ 构建并启动 MySQL + 后端 + 前端 → 导入 `deploy/demo-data.sql`（24 站坐标 + 36 条官方候选）→ 打印本机与手机访问地址。

```
git clone https://github.com/wujianshuo/subway.git
cd subway
双击 install.bat
```

要点：

- 地图需要高德「Web端(JS API)」Key：把 `VITE_AMAP_WEB_KEY` / `VITE_AMAP_SECURITY_CODE` 填进 `deploy/.env` 后重跑一次 install.bat（前端会重新构建）。
- 默认走 HTTP 免证书模式（`docker-compose.http.yml` + `nginx/metro2-http.conf`），端口取 `HTTP_PORT`，默认 8081，手机同网直接访问 `http://电脑IP:8081/`。
- 正式对外用 HTTPS：只加 `-f deploy/docker-compose.yml`，先用 `gen-self-signed.sh` 或 certbot 生成 `deploy/nginx/certs/`。
- 数据库表结构由后端 Flyway 自动创建（V1-V16），不需要手工执行 SQL。
- 手机在外部网络：运行 `tunnel.bat`（Cloudflare 免费临时域名）。

### 手工命令（等价于 install.bat）

```powershell
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.http.yml --env-file deploy/.env up -d --build
Get-Content deploy/demo-data.sql -Raw | docker exec -i metro2-toilet-mysql mysql -uroot -p你的root口令 metro2_toilet
docker restart metro2-toilet-backend
```

### 停止 / 卸载

```powershell
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.http.yml --env-file deploy/.env stop   # 停止，保留数据
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.http.yml --env-file deploy/.env down -v  # 删除容器与数据卷
```