# é¨ç²æ‡ä¶è´æ

æ¬ç®å•æ¯èèŒäå‘åƒç¨ç„éç®ïŒäæ¯äšå¡ä£çã‚

## æ‡ä¶

| æ‡ä¶ | ç¨é” |
|---|---|
| docker-compose.yml | çŸä§ç–æ’ïšMySQL + åç¯ + Nginxã‚MySQL äå¹å–å‘åƒç¯å£ |
| docker-compose.dev.yml | å€å‘è†ç–ïšæŠ 3307 å‘åƒå°æ¬æºïŒæ¹ä¿ç¬è«åŒ IDE ç´è |
| .env.example | å˜éæ…å•äè´æã‚åå¶æ .env åå«å™ïŒ.env äå¥å“ |
| backend.Dockerfile | åç¯éœåïšMaven æ„åº + Temurin 11 èèŒ |
| frontend.Dockerfile | åç¯éœåïšNode 20 æ„åº + Nginx æä›é™æç™ç¹ |
| nginx/metro2.conf | HTTPSãå‰å¨åå”å´ãæ¥å£åå‘ä£ç†ãé™æç“å˜ãäŒç§éæ |
| gen-self-signed.sh | å…ç‘è•ç¹ç¨ç„èªç¾èä¦çŸæèšæ¬ |

## å¸ç¨å½ä¤

å¯å¨æ°æ®å“ïˆå€å‘ï‰ïš

    docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.dev.yml --env-file deploy/.env up -d mysql

å¯å¨æ´å—ïˆçŸä§ï‰ïš

    docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d --build

åªç‹éç®æ¯å¦åˆæ•ïŒäå¯å¨å¹å¨ïš

    docker compose -f deploy/docker-compose.yml --env-file deploy/.env config --quiet

## æ°æ®å“è¿é®è¹çŒ

çŸä§ç–æ’éŒæ¡æ‰ ports æ å„ç™ mysqlïŒåªæ‰ expose: 3306ïŒ
å æ¤å¿ä»æºä¥å–æ æ•è¿é®æ°æ®å“ïŒå¹å¨ç‘çœå…ç„åç¯æè½èäŠã‚
å€å‘åºæ¯èæ¬æºç´èæ¶ïŒå…é»æ¾åå  -f deploy/docker-compose.dev.ymlïŒ
é¿åæŠå€å‘ç¨ç„ç¯å£æ´é²ä æ¯å¦å°çŸä§ã‚

## æ°æ®å“ç“æ„ç±èèŸè£

ç“æ„èšæ¬å²çŸä€å° backend/src/main/resources/db/migration/ïŒç±åç¯å¯å¨æ¶ç„ Flyway æ§èŒïŒ
äåæ‚è½ database/initã‚åŸå åŒå‡ç§åæ•è ../docs/16-V0.5-æ°æ®å“èç»æ¹æˆ.mdã‚

## HTTPS

nginx/metro2.conf å‡åšèä¦æ¾å¨ deploy/nginx/certs/{fullchain.pem,privkey.pem}ã‚
æ£åç¯åƒä¿ç¨å—ä¡ä»èä¦ï›å…ç‘è•ç¹æ§èŒ bash deploy/gen-self-signed.sh çŸæèªç¾èä¦ã‚
æ¡æ‰èä¦æ¶ web å¹å¨äšå¯å¨å±è¥ïŒè™æ¯å»æç„ïšäåè¸å¨æªå¯ç¨ HTTPS ç„æ…åµä‹å¹å–æä›æå¡ã‚
å‚æœç®åé€èåˆåšç¯ HTTP å…ç‘éŒèïŒå¯å¨ nginx éç®éŒä´æ¶æ¹ç¨ 80 ç¯å£ server å—ïŒ
äèæŠçŸä§ç¯åƒç„ ADMIN_COOKIE_SECURE è¾äº false æ¥ç•è‡å¯å¨èªæ€ã‚
