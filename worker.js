export default {
  async fetch(request, env) {
    const cors = {
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "POST, OPTIONS, GET",
      "Access-Control-Allow-Headers": "Content-Type"
    };

    if (request.method === "OPTIONS") {
      return new Response(null, { headers: cors });
    }

    if (request.method === "GET") {
      return Response.json(
        { status: "TUFHAN API is running" },
        { headers: cors }
      );
    }

    if (request.method !== "POST") {
      return Response.json(
        { error: "Method not allowed" },
        { status: 405, headers: cors }
      );
    }

    try {
      if (!env.GEMINI_API_KEY) {
        return Response.json(
          { error: "Gemini API key missing" },
          { status: 500, headers: cors }
        );
      }

      const body = await request.json();
      const message = String(body.message || "").trim();

      if (!message || message.length > 4000) {
        return Response.json(
          { error: "Message is empty or too long" },
          { status: 400, headers: cors }
        );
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
            systemInstruction: {
              parts: [{
                text: "You are TUFHAN JARVIS, a friendly personal AI assistant. Reply naturally in Hindi or Hinglish according to the user's language. Be helpful, respectful and concise."
              }]
            },
            contents: [{
              parts: [{ text: message }]
            }]
          })
        }
      );

      const data = await response.json();

      if (!response.ok) {
        return Response.json(
          { error: "Gemini API request failed", details: data.error?.message || "Unknown error" },
          { status: 502, headers: cors }
        );
      }

      const reply =
        data.candidates?.[0]?.content?.parts
          ?.map(part => part.text || "")
          .join("") || "Dost, mujhe jawab nahi mila.";

      return Response.json({ reply }, { headers: cors });

    } catch (error) {
      return Response.json(
        { error: "Server error", details: error.message },
        { status: 500, headers: cors }
      );
    }
  }
};
