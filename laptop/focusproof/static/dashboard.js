// FocusProof laptop dashboard: polls the server, draws markers + timeline.
const $ = (id) => document.getElementById(id);
const COLOR = { focused: "#1b3fd6", drifting: "#f5a524", distracted: "#e5484d", break: "#7c6cff" };
let lastFrameId = -1;

async function fetchState() {
  try {
    const r = await fetch("/api/state", { cache: "no-store" });
    const s = await r.json();
    render(s);
  } catch (e) {
    $("conn").textContent = "reconnecting";
  } finally {
    setTimeout(fetchState, 150);
  }
}

function render(s) {
  $("conn").textContent = s.connected ? (s.reconnecting ? "reconnecting…" : "phone linked") : "waiting for phone";
  $("fps").textContent = `${s.fps.toFixed(1)} fps`;
  $("delay").textContent = `${s.latency_ms.toFixed(0)} ms`;
  $("head").textContent = `yaw ${s.head_angle[0]} · pitch ${s.head_angle[1]} · roll ${s.head_angle[2]}`;
  $("eyes").textContent = s.eye_state;
  $("label").textContent = s.label;
  $("focus").textContent = `${s.focus_percent}%`;
  $("frames").textContent = s.frame_id;
  $("mode").textContent = s.mode;
  $("reason").textContent = s.reason || "—";
  const badge = $("badge");
  badge.textContent = s.state;
  badge.className = "badge " + s.state;

  const t = s.time_left;
  $("timer").textContent = `${String(Math.floor(t / 60)).padStart(2, "0")}:${String(t % 60).padStart(2, "0")}`;

  $("goals").innerHTML = s.goals.map(([g, d]) => `<li class="${d ? "done" : ""}">${d ? "✓" : "○"} ${esc(g)}</li>`).join("");
  $("thoughts").innerHTML = s.thoughts.length
    ? s.thoughts.map((th) => `<li>${fmt(th.t)} ${esc(th.text)}</li>`).join("")
    : '<li class="empty">none yet</li>';

  $("log").innerHTML = [...s.events].reverse().map((e) => `<li><span class="t">${fmt(e.t)}</span>${esc(e.text)}</li>`).join("");

  // AI focus judge panel
  $("j-model").textContent = s.llm_model ? `${s.llm_model} · ${s.llm_interval_s}s` : "off";
  const j = s.judge || {};
  $("j-verdict").textContent = j.ok ? `${j.verdict} (${Math.round((j.confidence || 0) * 100)}%)` : (s.llm_ready ? "thinking…" : "rules fallback");
  $("j-verdict").style.color = j.verdict === "distracted" ? "#e5484d" : j.verdict === "thinking" ? "#f5a524" : "#30c48d";
  $("j-why").textContent = j.why || "—";

  if (s.frame_id !== lastFrameId) {
    lastFrameId = s.frame_id;
    $("cam").src = `/frame?f=${s.frame_id}`;
  }
  drawOverlay(s);
  drawTimeline(s.timeline);
}

function drawOverlay(s) {
  const img = $("cam");
  const c = $("overlay");
  const rect = img.getBoundingClientRect();
  if (!rect.width) return;
  c.width = rect.width;
  c.height = rect.height;
  const ctx = c.getContext("2d");
  ctx.clearRect(0, 0, c.width, c.height);
  const [fw, fh] = s.frame_size;
  if (!fw || !fh) return;

  // Mirror to match the mirrored <img>.
  const map = (p) => [(1 - p[0]) * c.width, p[1] * c.height];

  if (s.face_points?.length) {
    ctx.beginPath();
    s.face_points.forEach((p, i) => {
      const [x, y] = map(p);
      i ? ctx.lineTo(x, y) : ctx.moveTo(x, y);
    });
    ctx.closePath();
    ctx.strokeStyle = COLOR[s.state] || "#fff";
    ctx.lineWidth = 2;
    ctx.stroke();
  }
  if (s.eye_points?.length) {
    ctx.fillStyle = s.eye_state === "closed" ? "#e5484d" : "#30c48d";
    for (const p of s.eye_points) {
      const [x, y] = map(p);
      ctx.beginPath();
      ctx.arc(x, y, 3, 0, Math.PI * 2);
      ctx.fill();
    }
  }
}

function drawTimeline(rows) {
  const c = $("timeline");
  const w = c.getBoundingClientRect().width;
  c.width = w; c.height = 64;
  const ctx = c.getContext("2d");
  ctx.clearRect(0, 0, w, 64);
  if (!rows.length) return;
  const span = rows[rows.length - 1].t || 1;
  const bw = w / rows.length;
  rows.forEach((r, i) => {
    ctx.fillStyle = COLOR[r.state] || "#333";
    ctx.fillRect(i * bw, 16, Math.max(1, bw + 0.5), 32);
  });
  ctx.fillStyle = "#8a97b8";
  ctx.font = "11px ui-sans-serif";
  ctx.fillText("start", 0, 12);
  ctx.fillText(`${Math.round(span)}s`, w - 28, 12);
}

const esc = (x) => String(x).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));
const fmt = (t) => `${String(Math.floor(t / 60)).padStart(2, "0")}:${String(Math.floor(t % 60)).padStart(2, "0")}`;

async function pollDrift() {
  try {
    const d = await fetch("/api/drift", { cache: "no-store" }).then((r) => r.json());
    $("drift").innerHTML = d.suggest
      ? `<b style="color:#f5a524">Break suggested now.</b> ${esc(d.reason)}`
      : esc(d.reason) + " <span class='muted'>(labelled sample history)</span>";
  } catch (e) { /* ignore */ }
  setTimeout(pollDrift, 5000);
}

fetch("/api/meta").then((r) => r.json()).then((m) => ($("wsurl").textContent = m.ws_url)).catch(() => {});
fetchState();
pollDrift();
