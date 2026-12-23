<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>
body{margin:0;height:100vh;display:flex;flex-direction:column;background:#050b14;color:#e6f6ff;font-family:sans-serif}
h2{text-align:center;color:#3ad0ff;margin:12px}
#status{text-align:center;font-size:13px;opacity:.7}
#chat{flex:1;overflow:auto;padding:12px}
#chat div{margin:8px 0;padding:10px;border-radius:10px;background:#10243a}
#chat div.user{background:#0b5c7a}
button{margin:12px;padding:16px;font-size:18px;border:0;border-radius:30px;background:#3ad0ff;color:#000}
</style>
</head>
<body>
<h2>TUFHAN JARVIS</h2>
<div id="status">Shuru ho raha hai...</div>
<div id="chat"></div>
<button onclick="AndroidBridge.listen()">🎤 Bolo</button>
<script>
const TUFHAN_API = "https://tufhan-jarvis-api.kuttakhan00332.workers.dev";

function add(who, text) {
  const chat = document.getElementById("chat");
  const d = document.createElement("div");
  d.className = who;
  d.textContent = text;
  chat.appendChild(d);
  chat.scrollTop = chat.scrollHeight;
}
function onVoiceStatus(t) {
  document.getElementById("status").textContent = t;
}
async function reply(q) {
  try {
    const r = await fetch(TUFHAN_API, {
      method: "POST",
      headers: {"Content-Type": "application/json"},
      body: JSON.stringify({message: q})
    });
    const data = await r.json();
    if (!r.ok) {
      return "Error " + r.status + ": " + (data.details || data.error);
    }
    return data.reply || "Dost, AI ka jawab nahi mila.";
  } catch (e) {
    return "Network error: " + e.message;
  }
}
async function onVoiceResult(q) {
  if (!q || !q.trim()) return;
  add("user", q);
  onVoiceStatus("Jawab aa raha hai...");
  const answer = await reply(q.trim());
  add("ai", answer);
  onVoiceStatus("TUFHAN taiyar hai");
  AndroidBridge.speak(answer);
}
</script>
</body>
</html>
