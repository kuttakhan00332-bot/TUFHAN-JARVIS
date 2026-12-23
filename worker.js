export default {
  async fetch(request, env) {
    const cors = {
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "POST, OPTIONS, GET",
      "Access-Control-Allow-Headers": "Content-Type"
    };
    const send = (data, status = 200) =>
      Response.json(data, { status, headers: cors });

    if (request.method === "OPTIONS") return new Response(null, { headers: cors });
    if (request.method === "GET") return send({ status: "TUFHAN API is running" });
    if (request.method !== "POST") return send({ error: "Method not allowed" }, 405);

    try {
      if (!env.GEMINI_API_KEY) return send({ error: "Gemini API key missing" }, 500);

      const body = await request.json();
      const message = String(body.message || "").trim();
      if (!message || message.length > 4000) {
        return send({ error: "Message is empty or too long" }, 400);
      }

      const response = await fetch(
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
        {
          method: "POST",
          headers: {
            "Content-Type": "application/json",
            "x-goog-api-key": env.GEMINI_API_KEY
          },
          body: JSON.stringify({
            systemInstruction: { parts: [{ text:
              "You are TUFHAN JARVIS, a friendly personal AI assistant. Reply in Hindi or Hinglish as the user speaks. Be helpful and concise." }] },
            contents: [{ parts: [{ text: message }] }]
          })
        }
      );

      const data = await response.json();
      if (!response.ok) {
        return send({ error: "Gemini failed", details: data.error?.message }, 502);
      }
      const reply = data.candidates?.[0]?.content?.parts
        ?.map(p => p.text || "").join("") || "Dost, jawab nahi mila.";
      return send({ reply });
    } catch (error) {
      return send({ error: "Server error", details: error.message }, 500);
    }
  }
};
