import express from "express";
import cors from "cors";
import { createServer } from "node:http";
import { Server } from "socket.io";
import pg from "pg";
import jwt from "jsonwebtoken";
import rateLimit from "express-rate-limit";
import { randomInt, randomUUID } from "node:crypto";

const { Pool } = pg;
const app = express();
app.use(cors({ origin: process.env.CORS_ORIGIN?.split(",") || "*" }));
app.use(express.json({ limit: "1mb" }));
app.use("/auth/otp", rateLimit({ windowMs: 15 * 60 * 1000, limit: 8, standardHeaders: true, legacyHeaders: false }));

const httpServer = createServer(app);
const io = new Server(httpServer, { cors: { origin: process.env.CORS_ORIGIN?.split(",") || "*" } });
const databaseConfig = process.env.DATABASE_URL ? {
  connectionString: process.env.DATABASE_URL,
  ssl: process.env.DATABASE_SSL === "false" ? false : { rejectUnauthorized: false }
} : null;
// Keep Messenger tables isolated from every other NEXUS project sharing this database.
const pool = databaseConfig ? new Pool({
  ...databaseConfig,
  options: "-c search_path=nexus_messenger,public"
}) : null;
const PORT = Number(process.env.PORT || 3000);
const JWT_SECRET = process.env.JWT_SECRET;
const TWILIO_ACCOUNT_SID = process.env.TWILIO_ACCOUNT_SID;
const TWILIO_AUTH_TOKEN = process.env.TWILIO_AUTH_TOKEN;
const TWILIO_VERIFY_SERVICE_SID = process.env.TWILIO_VERIFY_SERVICE_SID;
const DEMO_OTP = process.env.DEMO_OTP === "true";
const DEMO_CODE = "123456";

function requireConfig() {
  if (!pool) throw Object.assign(new Error("DATABASE_URL is not configured"), { status: 503 });
}
function auth(req, res, next) {
  try {
    const token = (req.headers.authorization || "").replace(/^Bearer\s+/i, "");
    if (!token || !JWT_SECRET) throw new Error("unauthorized");
    req.user = jwt.verify(token, JWT_SECRET);
    next();
  } catch {
    res.status(401).json({ error: "Требуется авторизация" });
  }
}
function validPhone(phone) { return typeof phone === "string" && /^\+[1-9]\d{7,14}$/.test(phone); }
function makeNexusId() { return "NX" + randomInt(10000000, 99999999); }
async function uniqueNexusId(client) {
  for (let i = 0; i < 12; i++) {
    const id = makeNexusId();
    const found = await client.query("SELECT 1 FROM users WHERE nexus_id=$1", [id]);
    if (!found.rowCount) return id;
  }
  throw new Error("Не удалось создать NEXUS ID");
}
async function sendOtp(phone) {
  if (DEMO_OTP) return;
  if (!TWILIO_ACCOUNT_SID || !TWILIO_AUTH_TOKEN || !TWILIO_VERIFY_SERVICE_SID) {
    throw Object.assign(new Error("SMS-провайдер не настроен. Добавьте секреты Twilio в переменные окружения сервера."), { status: 503 });
  }
  const url = `https://verify.twilio.com/v2/Services/${TWILIO_VERIFY_SERVICE_SID}/Verifications`;
  const body = new URLSearchParams({ To: phone, Channel: "sms" });
  const response = await fetch(url, {
    method: "POST",
    headers: { Authorization: "Basic " + Buffer.from(TWILIO_ACCOUNT_SID + ":" + TWILIO_AUTH_TOKEN).toString("base64"), "Content-Type": "application/x-www-form-urlencoded" },
    body
  });
  const data = await response.json();
  if (!response.ok) throw Object.assign(new Error(data.message || "Не удалось отправить SMS"), { status: 502 });
}
async function verifyOtp(phone, code) {
  const url = `https://verify.twilio.com/v2/Services/${TWILIO_VERIFY_SERVICE_SID}/VerificationCheck`;
  const body = new URLSearchParams({ To: phone, Code: code });
  const response = await fetch(url, {
    method: "POST",
    headers: { Authorization: "Basic " + Buffer.from(TWILIO_ACCOUNT_SID + ":" + TWILIO_AUTH_TOKEN).toString("base64"), "Content-Type": "application/x-www-form-urlencoded" },
    body
  });
  const data = await response.json();
  if (!response.ok) throw Object.assign(new Error(data.message || "Ошибка проверки кода"), { status: 502 });
  return data.status === "approved";
}

app.get("/health", async (_req, res) => {
  let database = "not_configured";
  if (pool) {
    try { await pool.query("SELECT 1"); database = "connected"; }
    catch { database = "error"; }
  }
  res.json({ ok: true, service: "NEXUS Messenger API", version: "0.2.0", database, auth_mode: DEMO_OTP ? "demo" : "sms" });
});

app.post("/auth/otp/start", async (req, res, next) => {
  try {
    requireConfig();
    if (!validPhone(req.body?.phone)) return res.status(400).json({ error: "Укажи номер в международном формате, например +380..." });
    await sendOtp(req.body.phone);
    res.json({ ok: true, message: "Код подтверждения отправлен" });
  } catch (e) { next(e); }
});

app.post("/auth/otp/verify", async (req, res, next) => {
  const client = pool ? await pool.connect() : null;
  try {
    requireConfig();
    const { phone, code } = req.body || {};
    if (!validPhone(phone) || typeof code !== "string" || !/^\d{4,10}$/.test(code)) return res.status(400).json({ error: "Проверь номер и код" });
    if (!DEMO_OTP && (!TWILIO_ACCOUNT_SID || !TWILIO_AUTH_TOKEN || !TWILIO_VERIFY_SERVICE_SID)) return res.status(503).json({ error: "SMS-провайдер не настроен" });
    const approved = DEMO_OTP ? code === DEMO_CODE : await verifyOtp(phone, code);
    if (!approved) return res.status(400).json({ error: "Неверный или просроченный код" });
    await client.query("BEGIN");
    let result = await client.query("SELECT id, phone, nexus_id, display_name, avatar_url, status FROM users WHERE phone=$1", [phone]);
    let user = result.rows[0];
    const needsProfile = !user || user.display_name === "Пользователь";
    if (!user) {
      const nexusId = await uniqueNexusId(client);
      result = await client.query(
        "INSERT INTO users(phone,nexus_id,display_name) VALUES($1,$2,$3) RETURNING id,phone,nexus_id,display_name,avatar_url,status",
        [phone, nexusId, "Пользователь"]
      );
      user = result.rows[0];
    }
    await client.query("COMMIT");
    const token = jwt.sign({ sub: user.id, nexusId: user.nexus_id }, JWT_SECRET, { expiresIn: "30d" });
    res.json({ ok: true, token, needs_profile: needsProfile, user });
  } catch (e) {
    if (client) await client.query("ROLLBACK").catch(() => {});
    next(e);
  } finally { client?.release(); }
});

app.post("/auth/profile/setup", auth, async (req, res, next) => {
  try {
    requireConfig();
    const firstName = typeof req.body?.firstName === "string" ? req.body.firstName.trim().slice(0, 32) : "";
    const lastName = typeof req.body?.lastName === "string" ? req.body.lastName.trim().slice(0, 32) : "";
    if (!firstName) return res.status(400).json({ error: "Введи имя" });
    const displayName = [firstName, lastName].filter(Boolean).join(" ");
    const result = await pool.query(
      "UPDATE users SET display_name=$1, updated_at=NOW() WHERE id=$2 RETURNING id,phone,nexus_id,display_name,avatar_url,status",
      [displayName, req.user.sub]
    );
    if (!result.rowCount) return res.status(404).json({ error: "Аккаунт не найден" });
    res.json({ ok: true, user: result.rows[0] });
  } catch (e) { next(e); }
});

app.get("/me", auth, async (req, res, next) => {
  try {
    requireConfig();
    const result = await pool.query("SELECT id, phone, nexus_id, display_name, avatar_url, status FROM users WHERE id=$1", [req.user.sub]);
    if (!result.rowCount) return res.status(404).json({ error: "Аккаунт не найден" });
    res.json({ user: result.rows[0] });
  } catch (e) { next(e); }
});

app.patch("/me", auth, async (req, res, next) => {
  try {
    requireConfig();
    const name = typeof req.body?.displayName === "string" ? req.body.displayName.trim().slice(0, 40) : null;
    const status = typeof req.body?.status === "string" ? req.body.status.trim().slice(0, 120) : null;
    if (name === null && status === null) return res.status(400).json({ error: "Нет данных для изменения" });
    const result = await pool.query(
      "UPDATE users SET display_name=COALESCE($1,display_name), status=COALESCE($2,status), updated_at=NOW() WHERE id=$3 RETURNING id,phone,nexus_id,display_name,avatar_url,status",
      [name, status, req.user.sub]
    );
    res.json({ user: result.rows[0] });
  } catch (e) { next(e); }
});

app.get("/users/:nexusId", auth, async (req, res, next) => {
  try {
    requireConfig();
    const result = await pool.query("SELECT nexus_id,display_name,avatar_url,status FROM users WHERE upper(nexus_id)=upper($1)", [req.params.nexusId]);
    if (!result.rowCount) return res.status(404).json({ error: "Пользователь не найден" });
    res.json({ user: result.rows[0] });
  } catch (e) { next(e); }
});

app.get("/chats", auth, async (req, res, next) => {
  try {
    requireConfig();
    const result = await pool.query(
      `SELECT c.id,c.title,c.is_group,c.created_at,
        COALESCE(json_agg(json_build_object('nexusId',u.nexus_id,'displayName',u.display_name)) FILTER (WHERE u.id IS NOT NULL),'[]') AS members
       FROM chats c JOIN chat_members mine ON mine.chat_id=c.id AND mine.user_id=$1
       LEFT JOIN chat_members cm ON cm.chat_id=c.id LEFT JOIN users u ON u.id=cm.user_id
       GROUP BY c.id ORDER BY c.created_at DESC`, [req.user.sub]
    );
    res.json({ chats: result.rows });
  } catch (e) { next(e); }
});

app.post("/chats/direct", auth, async (req, res, next) => {
  const client = pool ? await pool.connect() : null;
  try {
    requireConfig();
    const nexusId = String(req.body?.nexusId || "").trim().toUpperCase();
    const other = await client.query("SELECT id FROM users WHERE nexus_id=$1", [nexusId]);
    if (!other.rowCount) return res.status(404).json({ error: "Пользователь не найден" });
    if (other.rows[0].id === req.user.sub) return res.status(400).json({ error: "Нельзя создать чат с самим собой" });
    await client.query("BEGIN");
    let found = await client.query(
      `SELECT c.id FROM chats c
       JOIN chat_members a ON a.chat_id=c.id AND a.user_id=$1
       JOIN chat_members b ON b.chat_id=c.id AND b.user_id=$2
       WHERE c.is_group=false
       AND (SELECT COUNT(*) FROM chat_members x WHERE x.chat_id=c.id)=2 LIMIT 1`,
      [req.user.sub, other.rows[0].id]
    );
    let chatId = found.rows[0]?.id;
    if (!chatId) {
      chatId = randomUUID();
      await client.query("INSERT INTO chats(id,is_group) VALUES($1,false)", [chatId]);
      await client.query("INSERT INTO chat_members(chat_id,user_id) VALUES($1,$2),($1,$3)", [chatId, req.user.sub, other.rows[0].id]);
    }
    await client.query("COMMIT");
    res.json({ chatId });
  } catch (e) {
    if (client) await client.query("ROLLBACK").catch(() => {});
    next(e);
  } finally { client?.release(); }
});

app.get("/chats/:chatId/messages", auth, async (req, res, next) => {
  try {
    requireConfig();
    const member = await pool.query("SELECT 1 FROM chat_members WHERE chat_id=$1 AND user_id=$2", [req.params.chatId, req.user.sub]);
    if (!member.rowCount) return res.status(403).json({ error: "Нет доступа к этому чату" });
    const result = await pool.query(
      `SELECT m.id,m.body,m.created_at,u.nexus_id AS sender_nexus_id,u.display_name AS sender_name
       FROM messages m JOIN users u ON u.id=m.sender_id
       WHERE m.chat_id=$1 ORDER BY m.created_at DESC LIMIT 100`, [req.params.chatId]
    );
    res.json({ messages: result.rows.reverse() });
  } catch (e) { next(e); }
});

async function saveMessage(userId, chatId, body) {
  const member = await pool.query("SELECT 1 FROM chat_members WHERE chat_id=$1 AND user_id=$2", [chatId, userId]);
  if (!member.rowCount) throw Object.assign(new Error("Нет доступа к этому чату"), { status: 403 });
  const result = await pool.query(
    "INSERT INTO messages(chat_id,sender_id,body) VALUES($1,$2,$3) RETURNING id,chat_id,body,created_at",
    [chatId, userId, body.trim().slice(0, 4000)]
  );
  const user = await pool.query("SELECT nexus_id,display_name FROM users WHERE id=$1", [userId]);
  return { ...result.rows[0], senderNexusId: user.rows[0].nexus_id, senderName: user.rows[0].display_name };
}

app.post("/chats/:chatId/messages", auth, async (req, res, next) => {
  try {
    requireConfig();
    const body = typeof req.body?.text === "string" ? req.body.text.trim() : "";
    if (!body) return res.status(400).json({ error: "Сообщение пустое" });
    const message = await saveMessage(req.user.sub, req.params.chatId, body);
    io.to(req.params.chatId).emit("chat:message", message);
    res.status(201).json({ message });
  } catch (e) { next(e); }
});

io.use((socket, next) => {
  try {
    if (!JWT_SECRET) throw new Error("missing secret");
    socket.user = jwt.verify(socket.handshake.auth?.token || "", JWT_SECRET);
    next();
  } catch { next(new Error("unauthorized")); }
});
io.on("connection", socket => {
  socket.on("chat:join", async chatId => {
    try {
      requireConfig();
      const member = await pool.query("SELECT 1 FROM chat_members WHERE chat_id=$1 AND user_id=$2", [String(chatId), socket.user.sub]);
      if (member.rowCount) socket.join(String(chatId));
    } catch {}
  });
  socket.on("chat:message", async payload => {
    try {
      requireConfig();
      if (!payload?.chatId || typeof payload.text !== "string" || !payload.text.trim()) return;
      const message = await saveMessage(socket.user.sub, String(payload.chatId), payload.text);
      io.to(String(payload.chatId)).emit("chat:message", message);
    } catch (e) { socket.emit("chat:error", { error: e.message }); }
  });
});

app.use((err, _req, res, _next) => {
  console.error("NEXUS API:", err.message);
  res.status(err.status || 500).json({ error: err.status ? err.message : "Внутренняя ошибка сервера" });
});

async function start() {
  if (pool) {
    // Bootstrap the dedicated schema before opening queries with its search_path.
    const bootstrapPool = new Pool(databaseConfig);
    await bootstrapPool.query("CREATE SCHEMA IF NOT EXISTS nexus_messenger");
    await bootstrapPool.end();
    await pool.query(`
      CREATE TABLE IF NOT EXISTS users (
        id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
        phone TEXT UNIQUE NOT NULL,
        nexus_id TEXT UNIQUE NOT NULL,
        display_name TEXT NOT NULL DEFAULT 'Пользователь',
        avatar_url TEXT,
        status TEXT NOT NULL DEFAULT '',
        created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
        updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
      );
      CREATE TABLE IF NOT EXISTS chats (
        id UUID PRIMARY KEY,
        title TEXT,
        is_group BOOLEAN NOT NULL DEFAULT FALSE,
        created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
      );
      CREATE TABLE IF NOT EXISTS chat_members (
        chat_id UUID NOT NULL REFERENCES chats(id) ON DELETE CASCADE,
        user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
        PRIMARY KEY(chat_id,user_id)
      );
      CREATE TABLE IF NOT EXISTS messages (
        id BIGSERIAL PRIMARY KEY,
        chat_id UUID NOT NULL REFERENCES chats(id) ON DELETE CASCADE,
        sender_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        body TEXT NOT NULL CHECK(length(body) <= 4000),
        created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
      );
      CREATE INDEX IF NOT EXISTS messages_chat_created_idx ON messages(chat_id,created_at DESC);
    `);
    console.log("NEXUS database schema ready");
  } else console.warn("DATABASE_URL missing; database endpoints are disabled");
  httpServer.listen(PORT, "0.0.0.0", () => console.log(`NEXUS API listening on ${PORT}`));
}
start().catch(error => { console.error("Startup failed:", error); process.exit(1); });
