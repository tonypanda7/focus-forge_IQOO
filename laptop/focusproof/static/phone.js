// FocusProof phone simulator: real camera + WebSocket, same protocol as the app.
const $ = (id) => document.getElementById(id);
let ws = null;
let stream = null;
let streamTimer = null;
let lastState = { state: "focused", reason: "" };
let sessionStart = 0;
let duration = 90 * 60;
let goalsDone = [false, false];
let selfviewOn = false;

$("clock").textContent = new Date().toTimeString().slice(0, 5);

function show(id) {
  document.querySelectorAll(".screen").forEach((s) => s.classList.remove("active"));
  $(id).classList.add("active");
}

$("connect").onclick = async () => {
  const url = $("wsurl").value.trim();
  if (!url) return;
  ws = new WebSocket(url);
  ws.binaryType = "arraybuffer";
  ws.onopen = () => {
    $("conn-status").textContent = "connected";
    $("to-calibrate").disabled = false;
    ws.send(JSON.stringify({ type: "config", mode: $("mode").value, duration_s: Number($("timer").value) * 60,
      goals: [$("goal1").value, $("goal2").value] }));
  };
  ws.onclose = () => { $("conn-status").textContent = "disconnected"; };
  ws.onmessage = (e) => {
    const m = JSON.parse(e.data);
    if (m.type === "state") onState(m);
  };
};

function onState(m) {
  lastState = m;
  const orb = $("orb");
  orb.className = "orb " + m.state;
  $("p-reason").textContent = m.reason || (m.state === "focused" ? "Focused" : "");
  $("self-border").className = "selfview-border " + (m.state === "distracted" ? "distracted" : "");
  if (m.music_prompt) $("music").classList.remove("hidden");
}

$("to-calibrate").onclick = () => show("scr-calibrate");

$("cal-start").onclick = async () => {
  let n = 30;
  $("cal-count").textContent = n;
  await startCamera(true);
  const t = setInterval(() => {
    n -= 1;
    $("cal-count").textContent = Math.max(0, n);
    if (n <= 0) { clearInterval(t); startSession(); }
  }, 1000);
};
$("cal-skip").onclick = () => startSession();

async function startCamera(calibrating) {
  try {
    stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: "user", width: 640 } });
  } catch (e) {
    console.warn("no camera", e);
    return;
  }
  $("cam").srcObject = stream;
  const cv = document.createElement("canvas");
  cv.width = 480; cv.height = 360;
  const ctx = cv.getContext("2d");
  const video = $("cam");
  const send = () => {
    if (ws?.readyState === 1 && video.videoWidth) {
      ctx.drawImage(video, 0, 0, cv.width, cv.height);
      const ms = Date.now();
      cv.toBlob(async (b) => {
        if (b && ws?.readyState === 1) {
          ws.send(JSON.stringify({ event: "frame_time", ms }));
          ws.send(await b.arrayBuffer());
        }
      }, "image/jpeg", 0.6);
    }
  };
  clearInterval(streamTimer);
  streamTimer = setInterval(send, 200); // ~5 fps
}

function startSession() {
  sessionStart = Date.now();
  duration = Number($("timer").value) * 60;
  if (ws?.readyState === 1) ws.send(JSON.stringify({ type: "start" }));
  show("scr-session");
  if (!stream) startCamera(false);
  renderGoals();
  setInterval(updateTimer, 500);
}

function updateTimer() {
  const left = Math.max(0, duration - (Date.now() - sessionStart) / 1000);
  const h = Math.floor(left / 3600), m = Math.floor((left % 3600) / 60), s = Math.floor(left % 60);
  $("p-timer").textContent = `${String(h).padStart(2, "0")}:${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
}

function renderGoals() {
  const goals = [$("goal1").value, $("goal2").value];
  $("p-goals").innerHTML = goals.map((g, i) => `<li data-i="${i}" class="${goalsDone[i] ? "done" : ""}">${goalsDone[i] ? "✓" : "○"} ${g}</li>`).join("");
  $("p-goals").querySelectorAll("li").forEach((li) => (li.onclick = () => {
    const i = Number(li.dataset.i);
    goalsDone[i] = !goalsDone[i];
    if (goalsDone[i] && ws?.readyState === 1) ws.send(JSON.stringify({ event: "goal_done", goal: i }));
    renderGoals();
  }));
}

$("btn-park").onclick = () => {
  const text = prompt("What's on your mind?");
  if (text && ws?.readyState === 1) ws.send(JSON.stringify({ event: "thought", text }));
};
$("btn-selfview").onclick = () => {
  selfviewOn = !selfviewOn;
  $("cam").classList.toggle("hidden", !selfviewOn);
  $("self-border").classList.toggle("hidden", !selfviewOn);
  $("btn-selfview").textContent = selfviewOn ? "Hide self-view" : "Show self-view";
};
let breakOn = false;
$("btn-break").onclick = () => {
  breakOn = !breakOn;
  $("btn-break").textContent = breakOn ? "Resume" : "Break";
  if (ws?.readyState === 1) ws.send(JSON.stringify({ event: breakOn ? "break" : "break_end" }));
};
let holdTimer = null;
$("btn-cancel").onmousedown = $("btn-cancel").ontouchstart = () => {
  $("btn-cancel").textContent = "Hold 10s…";
  holdTimer = setTimeout(() => { if (ws?.readyState === 1) ws.send(JSON.stringify({ event: "cancel" })); showReport(); }, 10000);
};
["onmouseup", "onmouseleave", "ontouchend"].forEach((ev) => ($("btn-cancel")[ev] = () => {
  clearTimeout(holdTimer);
  $("btn-cancel").textContent = "Cancel (hold)";
}));
$("music-yes").onclick = () => { $("music").classList.add("hidden"); ws?.send(JSON.stringify({ event: "music_answer", accept: true })); };
$("music-no").onclick = () => { $("music").classList.add("hidden"); ws?.send(JSON.stringify({ event: "music_answer", accept: false })); };
$("to-report").onclick = showReport;

async function showReport() {
  clearInterval(streamTimer);
  if (ws?.readyState === 1) ws.send(JSON.stringify({ event: "end" }));
  const r = await fetch("/api/report").then((x) => x.json());
  $("r-focus").textContent = `${r.focus_percent}%`;
  $("r-summary").textContent = `${r.goals_done}/${r.goals_total} goals · ${Math.round(r.duration_s)}s${r.ended_early ? " · ended early" : ""}`;
  $("r-thoughts").innerHTML = r.thoughts.length ? r.thoughts.map((t) => `<li>${t.text}</li>`).join("") : '<li class="empty">none</li>';
  $("r-events").innerHTML = r.events.map((e) => `<li><span class="t">${Math.round(e.t)}s</span>${e.text}</li>`).join("");
  drawReportTimeline(r.timeline);
  show("scr-report");
}

function drawReportTimeline(rows) {
  const c = $("r-timeline"); const w = c.clientWidth || 340; c.width = w; c.height = 48;
  const ctx = c.getContext("2d"); const colors = { focused: "#1b3fd6", drifting: "#f5a524", distracted: "#e5484d", break: "#7c6cff" };
  if (!rows.length) return;
  const bw = w / rows.length;
  rows.forEach((r, i) => { ctx.fillStyle = colors[r.state] || "#333"; ctx.fillRect(i * bw, 10, Math.max(1, bw + 0.5), 28); });
}

fetch("/api/meta").then((r) => r.json()).then((m) => { $("wsurl").value = m.ws_url; });
