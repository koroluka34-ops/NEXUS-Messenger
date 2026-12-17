# NEXUS Messenger

Собственный Android-мессенджер NEXUS. Это отдельный продукт со своей Android-клиентской частью и собственным сервером — не клиент Telegram.

## Android
- Kotlin + Jetpack Compose.
- Начальный интерфейс: список диалогов, переписка, контакты и профиль.
- GitHub Actions собирает debug APK.

## Сервер (этап 1)
Node.js + Express + Socket.IO + PostgreSQL.
- Регистрация/вход по телефону через SMS OTP (Twilio Verify).
- Автоматическая выдача уникального NEXUS ID.
- Профиль: имя и статус.
- Создание личных чатов по NEXUS ID.
- Сохранение сообщений в PostgreSQL и realtime-доставка через Socket.IO.
- JWT-сессия, проверка членства в чате и ограничение частоты OTP-запросов.

### Переменные окружения сервера
Смотри `server/.env.example`. Настрой их в хостинге:
- `DATABASE_URL` — PostgreSQL connection string.
- `JWT_SECRET` — длинный случайный секрет (не публикуй его).
- `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_VERIFY_SERVICE_SID` — данные Twilio Verify для отправки SMS.
- `DATABASE_SSL=true` — включено по умолчанию для облачной PostgreSQL.

**Важно:** SMS-подтверждение не заработает, пока не подключён SMS-провайдер и не заданы его секреты. Twilio может взимать плату за SMS/проверки. Не добавляй секреты в GitHub-код и не отправляй их в чат. Для реальной работы сервера также нужна PostgreSQL-база.

### API
- `GET /health`
- `POST /auth/otp/start` — JSON: `{"phone":"+380..."}`
- `POST /auth/otp/verify` — JSON: `{"phone":"+380...","code":"123456"}`
- `GET /me` — Bearer JWT
- `PATCH /me` — `{"displayName":"...","status":"..."}`
- `GET /users/:nexusId`
- `GET /chats`
- `POST /chats/direct` — `{"nexusId":"NX12345678"}`
- `GET /chats/:chatId/messages`
- `POST /chats/:chatId/messages` — `{"text":"Привет"}`

## Что ещё не готово
Текущий Android-клиент пока не подключён к этим API: экран переписки всё ещё демонстрационный. Нет групповых чатов, загрузки фото/файлов, push-уведомлений и аудио-/видеозвонков. Звонки будут отдельным этапом на WebRTC. Не используй сервер в production до настройки секретов, базы данных, HTTPS и проверки безопасности.

## Сборка APK
Открой **Actions** в GitHub и запусти **Build NEXUS Android APK**. После успешной сборки скачай APK из раздела Artifacts.
