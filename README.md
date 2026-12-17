# NEXUS Messenger

Собственный Android-мессенджер NEXUS. Это отдельный продукт со своей Android-клиентской частью и собственным сервером — не клиент Telegram.

## Android-клиент
- Kotlin + Jetpack Compose, тёмный интерфейс.
- Подключение к серверу по HTTPS (адрес API вводится в приложении).
- Вход/регистрация по телефону через SMS-код.
- Сохранение JWT-сессии на устройстве.
- Отображение личного NEXUS ID.
- Создание личного чата по NEXUS ID.
- Загрузка истории и отправка сообщений через API.
- Список чатов и профиль.

## Сервер
Node.js + Express + Socket.IO + PostgreSQL.
- SMS OTP через Twilio Verify.
- Уникальный NEXUS ID при первом входе.
- Профиль пользователя.
- Личные чаты и сохранение сообщений в PostgreSQL.
- Realtime-события Socket.IO на сервере (клиентская подписка будет следующим шагом).
- JWT, проверка доступа к чатам, ограничение частоты OTP-запросов.

## Настройка сервера
Смотри `server/.env.example`. В хостинге нужно задать:
- `DATABASE_URL` — PostgreSQL connection string.
- `JWT_SECRET` — длинный случайный секрет (не публикуй его).
- `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_VERIFY_SERVICE_SID` — Twilio Verify.
- `DATABASE_SSL=true` — для облачной PostgreSQL.

SMS может быть платным. Не добавляй секреты в GitHub-код и не отправляй их в чат. Для работы приложения нужен развёрнутый сервер с HTTPS, PostgreSQL и настроенным SMS-провайдером.

## API
- `GET /health`
- `POST /auth/otp/start` — `{"phone":"+380..."}`
- `POST /auth/otp/verify` — `{"phone":"+380...","code":"123456"}`
- `GET /me` — Bearer JWT
- `PATCH /me` — обновление имени/статуса
- `GET /users/:nexusId`
- `GET /chats`
- `POST /chats/direct` — `{"nexusId":"NX12345678"}`
- `GET /chats/:chatId/messages`
- `POST /chats/:chatId/messages` — `{"text":"Привет"}`

## Что ещё не готово
Пока нет групповых чатов, загрузки фото/файлов, push-уведомлений, полноценного редактирования профиля и аудио-/видеозвонков. Клиент пока отправляет и загружает сообщения через REST; подписка на мгновенные события Socket.IO и обновление чатов в реальном времени — следующий этап. Не используй текущий прототип как production без отдельной проверки безопасности.

## Сборка APK
Открой **Actions** в GitHub. После успешной сборки скачай `NEXUS-Messenger-debug` в разделе Artifacts.
