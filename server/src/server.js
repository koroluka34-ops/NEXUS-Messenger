import express from "express";
import cors from "cors";
import { createServer } from "node:http";
import { Server } from "socket.io";

const app = express();
app.use(cors());
app.use(express.json({ limit: "1mb" }));
const httpServer = createServer(app);
const io = new Server(httpServer, { cors: { origin: "*" } });

app.get("/health", (_req, res) => res.json({ ok: true, service: "NEXUS Messenger API", version: "0.1.0" }));
io.on("connection", socket => {
  socket.on("chat:join", chatId => socket.join(String(chatId)));
  socket.on("chat:message", message => {
    if (!message || !message.chatId || !message.text) return;
    io.to(String(message.chatId)).emit("chat:message", {
      chatId: String(message.chatId),
      text: String(message.text).slice(0, 4000),
      senderId: String(message.senderId || "guest"),
      sentAt: new Date().toISOString()
    });
  });
});

const port = Number(process.env.PORT || 3000);
httpServer.listen(port, "0.0.0.0", () => console.log(`NEXUS API listening on ${port}`));
