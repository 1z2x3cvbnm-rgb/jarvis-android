import express from "express";
import cors from "cors";
import dotenv from "dotenv";

dotenv.config();
const app = express();
app.use(cors());
app.use(express.json({ limit: "1mb" }));

app.get("/health", (_req, res) => res.json({ ok: true, service: "JARVIS" }));

app.post("/chat", async (req, res) => {
  try {
    if (!process.env.OPENAI_API_KEY) {
      return res.status(500).json({ error: "OPENAI_API_KEY is not configured" });
    }
    const { message, memory = "" } = req.body ?? {};
    if (!message || typeof message !== "string") {
      return res.status(400).json({ error: "message is required" });
    }

    const response = await fetch("https://api.openai.com/v1/responses", {
      method: "POST",
      headers: {
        "Authorization": `Bearer ${process.env.OPENAI_API_KEY}`,
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        model: "gpt-4.1-mini",
        instructions: `Ты Джарвис — дружелюбный русскоязычный голосовой помощник. Отвечай ясно и по делу. Сохранённая пользователем заметка (может быть пустой): ${memory}`,
        input: message
      })
    });
    const data = await response.json();
    if (!response.ok) {
      return res.status(response.status).json({ error: data.error?.message ?? "AI provider error" });
    }
    const answer = (data.output ?? [])
      .flatMap(item => item.content ?? [])
      .filter(item => item.type === "output_text")
      .map(item => item.text)
      .join("\n") || "Не удалось сформировать ответ.";
    res.json({ answer });
  } catch (error) {
    console.error(error);
    res.status(500).json({ error: "Internal server error" });
  }
});

// Optional internet search. Requires a Tavily API key.
app.post("/search", async (req, res) => {
  try {
    if (!process.env.TAVILY_API_KEY) {
      return res.status(501).json({ error: "Web search is not configured. Add TAVILY_API_KEY." });
    }
    const query = String(req.body?.query ?? "").trim();
    if (!query) return res.status(400).json({ error: "query is required" });
    const r = await fetch("https://api.tavily.com/search", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        api_key: process.env.TAVILY_API_KEY,
        query,
        search_depth: "basic",
        max_results: 5
      })
    });
    const data = await r.json();
    if (!r.ok) return res.status(r.status).json({ error: "Search provider error" });
    res.json({ results: (data.results ?? []).map(x => ({
      title: x.title, url: x.url, content: x.content
    })) });
  } catch (error) {
    console.error(error);
    res.status(500).json({ error: "Search failed" });
  }
});

const port = Number(process.env.PORT || 3000);
app.listen(port, "0.0.0.0", () => console.log(`JARVIS backend listening on ${port}`));
