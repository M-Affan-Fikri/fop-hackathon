/* ============================================================
   SlotSync UM — frontend application logic
   Talks ONLY to the pure-Java backend at http://localhost:8080
   ============================================================ */

/* Backend URL: set in config.js (API_BASE_URL). Falls back to localhost
   so the app still works when opened locally with the Java server running. */
const API_BASE = window.API_BASE_URL || "http://localhost:8080";

/* ---------- State ---------- */
const state = {
  groups: [],
  selectedGroupId: null,
  lastMeetingId: null,
};

/* ---------- Shorthand helpers ---------- */
const $ = (id) => document.getElementById(id);

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
}

function toast(message) {
  const t = $("toast");
  t.textContent = message;
  t.classList.remove("hidden");
  clearTimeout(t._timer);
  t._timer = setTimeout(() => t.classList.add("hidden"), 3200);
}

/* ---------- Error banner: shows exact backend error code + message ---------- */
function showError(code, message, httpStatus) {
  $("errorCode").textContent = (httpStatus ? httpStatus + " " : "") + code;
  $("errorMessage").textContent = message || "(no message from server)";
  $("errorBanner").classList.remove("hidden");
  $("errorBanner").scrollIntoView({ behavior: "smooth", block: "nearest" });
}

function hideError() {
  $("errorBanner").classList.add("hidden");
}
$("errorClose").addEventListener("click", hideError);

/** Extracts { code, message } from an error response body (JSON or plain text). */
function parseErrorBody(raw) {
  try {
    const json = JSON.parse(raw);
    return { code: json.error || "UNKNOWN_ERROR", message: json.message || "" };
  } catch {
    return { code: "INVALID_RESPONSE", message: raw && raw.length < 300 ? raw : "Server returned a non-JSON error." };
  }
}

/* ---------- Core API fetch wrapper (CORS-safe, error banner aware) ---------- */
async function api(path, options = {}) {
  const config = { method: options.method || "GET", headers: options.headers || {} };
  if (options.body) config.body = options.body;

  let response;
  try {
    response = await fetch(API_BASE + path, config);
  } catch (networkErr) {
    showError("NETWORK_ERROR", "Cannot reach the Java backend at " + API_BASE +
      ". Is the server running? Start it with: java -cp out slotsync.SlotSyncApp --port 8080 --db slotsync-db.txt");
    throw networkErr;
  }

  if (!response.ok) {
    const raw = await response.text();
    const err = parseErrorBody(raw);
    // Show the exact custom-exception error code from the backend (e.g. NOT_FOUND,
    // VALIDATION_FAILED, BUSINESS_RULE_VIOLATED, AI_SERVICE_UNAVAILABLE).
    showError(err.code, err.message, response.status);
    const e = new Error(err.message || err.code);
    e.handled = true;
    throw e;
  }
  hideError();
  const text = await response.text();
  return text ? JSON.parse(text) : null;
}

function withSpinner(btn, label) {
  const original = btn.textContent;
  btn.disabled = true;
  btn.innerHTML = '<span class="spinner"></span>' + label;
  return () => { btn.disabled = false; btn.textContent = original; };
}

/* ---------- Tabs ---------- */
document.querySelectorAll(".tab").forEach((tab) => {
  tab.addEventListener("click", () => {
    document.querySelectorAll(".tab, .panel").forEach((n) => n.classList.remove("active"));
    tab.classList.add("active");
    $("tab-" + tab.dataset.tab).classList.add("active");
    if (tab.dataset.tab === "heatmap") loadHeatmap();
  });
});

/* ---------- Health badge ---------- */
async function checkHealth() {
  const badge = $("healthBadge");
  $("apiBase").textContent = API_BASE;
  try {
    const res = await fetch(API_BASE + "/api/health");
    if (res.ok) {
      badge.textContent = "● Server online";
      badge.className = "health up";
      return;
    }
    throw new Error();
  } catch {
    badge.textContent = "● Server offline — start the Java backend";
    badge.className = "health down";
  }
}

/* ============================================================
   TAB 1 — GROUP MANAGEMENT
   ============================================================ */
async function loadGroups() {
  const list = $("groupList");
  try {
    state.groups = await api("/api/v1/groups");
  } catch { return; } // error banner already shown

  list.innerHTML = "";
  if (!state.groups.length) {
    list.appendChild(el("p", "muted", "No groups yet — create one on the left."));
    return;
  }
  state.groups.forEach((g) => {
    const item = el("div", "group-item" + (g.groupId === state.selectedGroupId ? " selected" : ""));
    const left = el("div");
    left.appendChild(el("div", "g-name", g.name));
    left.appendChild(el("div", "g-meta", `Module: ${g.moduleCode} · Members: ${g.memberCount ?? 0}`));
    item.appendChild(left);
    item.appendChild(el("span", "badge", "ID: " + g.groupId));
    item.addEventListener("click", () => selectGroup(g.groupId));
    list.appendChild(item);
  });
}

async function selectGroup(groupId) {
  state.selectedGroupId = groupId;
  $("groupMembersCard").hidden = false;
  try {
    const detail = await api(`/api/v1/groups/${groupId}`);
    $("selectedGroupName").textContent = detail.name;
    const members = $("memberList");
    members.innerHTML = "";
    const rows = detail.members || [];
    if (!rows.length) {
      members.appendChild(el("p", "muted", "No members yet — upload a timetable in the “Timetable Upload” tab to add the first member."));
    }
    rows.forEach((m) => {
      const row = el("div", "member-row");
      row.appendChild(el("span", null, `👤 ${m.memberName}`));
      row.appendChild(el("span", "muted", `ID ${m.memberId} · ${m.slotCount ?? 0} classes`));
      members.appendChild(row);
    });
  } catch { return; }
  loadGroups();
}

$("groupForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  const done = withSpinner(e.target.querySelector("button"), "Creating…");
  try {
    const g = await api("/api/v1/groups", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        name: $("groupName").value.trim(),
        moduleCode: $("groupModule").value.trim().toUpperCase(),
      }),
    });
    toast(`Group “${g.name}” created`);
    $("groupName").value = "";
    $("groupModule").value = "";
    state.selectedGroupId = g.groupId;
    await loadGroups();
    await selectGroup(g.groupId);
    document.querySelector('.tab[data-tab="timetable"]').click();
  } catch {} finally { done(); }
});

$("refreshGroups").addEventListener("click", loadGroups);

/* ============================================================
   TAB 2 — TIMETABLE UPLOAD (AI Vision)
   ============================================================ */
$("timetableImage").addEventListener("change", () => {
  const file = $("timetableImage").files[0];
  const wrap = $("imagePreview");
  if (!file) { wrap.classList.add("hidden"); return; }
  const reader = new FileReader();
  reader.onload = () => {
    $("previewImg").src = reader.result;
    wrap.classList.remove("hidden");
  };
  reader.readAsDataURL(file);
});

/* Upscales an image file to at least 2000px wide using a canvas, so the vision
   model can reliably read the small time labels printed inside class blocks.
   Returns the original File if it is already large or cannot be processed. */
async function maybeUpscale(file) {
  try {
    if (file.type !== "image/png" && file.type !== "image/jpeg") return file;
    const url = URL.createObjectURL(file);
    try {
      const img = await new Promise((resolve, reject) => {
        const el = new Image();
        el.onload = () => resolve(el);
        el.onerror = reject;
        el.src = url;
      });
      if (img.width >= 2000) return file;
      const scale = Math.min(4, Math.ceil(2000 / img.width));
      const canvas = document.createElement("canvas");
      canvas.width = img.width * scale;
      canvas.height = img.height * scale;
      const ctx = canvas.getContext("2d");
      ctx.imageSmoothingEnabled = true;
      ctx.imageSmoothingQuality = "high";
      ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
      const blob = await new Promise((resolve) =>
        canvas.toBlob((b) => resolve(b), "image/png"));
      if (!blob) return file;
      return new File([blob], file.name.replace(/\.(jpe?g)$/i, ".png") || "timetable.png",
        { type: "image/png" });
    } finally {
      URL.revokeObjectURL(url);
    }
  } catch {
    return file; // fall back to the original file on any error
  }
}

$("timetableForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  if (!state.selectedGroupId) {
    showError("NO_GROUP_SELECTED", "Create or select a study group first (Groups tab).");
    return;
  }
  const file = $("timetableImage").files[0];
  if (!file) return;

  const btn = e.target.querySelector("button[type=submit]");
  const done = withSpinner(btn, "AI is reading the screenshot…");

  try {
    // Upscale small screenshots 2x: significantly improves the vision model's
    // OCR accuracy on the time text printed inside each class block.
    const processed = await maybeUpscale(file);
    const form = new FormData();
    form.append("image", processed, processed.name || "timetable.png");
    form.append("memberId", $("memberId").value.trim());
    form.append("memberName", $("memberName").value.trim());

    const result = await api(`/api/v1/groups/${state.selectedGroupId}/timetables/parse`, {
      method: "POST",
      body: form, // fetch sets multipart boundary automatically
    });

    hideError();
    $("parseResult").classList.remove("hidden");
    $("blocksParsed").textContent = `${result.blocksParsed} class block(s) for ${result.memberName}`;
    const body = $("blocksBody");
    body.innerHTML = "";
    (result.blocks || []).forEach((b) => {
      const tr = el("tr");
      [b.dayOfWeek, b.startTime, b.endTime, b.courseCode, b.activityType, b.venue]
        .forEach((v) => tr.appendChild(el("td", null, v ?? "—")));
      body.appendChild(tr);
    });
    toast(`Parsed ${result.blocksParsed} blocks for ${result.memberName}`);
    loadGroups();
  } catch {} finally { done(); }
});

/* ============================================================
   TAB 3 — WEEKLY HEATMAP (08:00–22:00)
   ============================================================ */
function heatColor(conflictCount, totalMembers) {
  if (totalMembers === 0 || conflictCount === 0) return "#c9f0d4";           // everyone free
  const ratio = conflictCount / totalMembers;
  if (ratio >= 1) return "#ef9a9a";                                          // fully busy
  if (ratio >= 0.5) return "#fbc4b0";                                        // most busy
  return "#fdeea7";                                                          // some busy
}

async function loadHeatmap() {
  if (!state.selectedGroupId) {
    $("heatmapWrap").innerHTML = '<p class="muted">Select a group first (Groups tab), then reload.</p>';
    return;
  }
  const wrap = $("heatmapWrap");
  wrap.innerHTML = '<p class="muted">Loading heatmap…</p>';
  let data;
  try {
    data = await api(`/api/v1/groups/${state.selectedGroupId}/heatmap`);
  } catch {
    wrap.innerHTML = "";
    return;
  }

  wrap.innerHTML = "";
  const grid = el("div", "heat-grid");

  // header row: hours 08:00 → 21:00 (14 slots)
  grid.appendChild(el("div", "heat-head", ""));
  const total = data.totalMembers || 0;
  for (let h = 8; h < 22; h++) {
    grid.appendChild(el("div", "heat-head", String(h).padStart(2, "0")));
  }

  (data.days || []).forEach((day) => {
    grid.appendChild(el("div", "heat-rowlabel", day.dayOfWeek.slice(0, 3).toUpperCase()));
    const slots = day.hourlySlots || [];
    for (let h = 8; h < 22; h++) {
      const slot = slots.find((s) => parseInt(s.startTime, 10) === h) || {
        startTime: String(h).padStart(2, "0") + ":00",
        conflictCount: 0,
        freeMembers: [], busyMembers: [],
      };
      const cell = el("div", "heat-cell", slot.conflictCount > 0 ? String(slot.conflictCount) : "");
      cell.style.background = heatColor(slot.conflictCount, total);
      cell.title = `${day.dayOfWeek} ${slot.startTime}`;
      cell.addEventListener("click", () => {
        const tip = $("heatmapTooltip");
        tip.innerHTML = `<strong>${day.dayOfWeek} ${slot.startTime}</strong><br>` +
          `🔴 Busy (${slot.conflictCount}/${total}): ${(slot.busyMembers || []).join(", ") || "—"}<br>` +
          `🟢 Free: ${(slot.freeMembers || []).join(", ") || "—"}`;
        tip.classList.remove("hidden");
      });
      grid.appendChild(cell);
    }
  });

  wrap.appendChild(grid);
  $("heatmapTooltip").textContent = `Click any cell to see who is free/busy. Total members: ${total}`;
  $("heatmapTooltip").classList.remove("hidden");
}

$("loadHeatmap").addEventListener("click", loadHeatmap);

/* ============================================================
   TAB 4 — SMART RECOMMENDATIONS
   ============================================================ */
$("recForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  if (!state.selectedGroupId) {
    showError("NO_GROUP_SELECTED", "Create or select a study group first (Groups tab).");
    return;
  }
  const days = [...$("recDays").querySelectorAll("input:checked")].map((c) => c.value).join(",");
  const params = new URLSearchParams({
    durationMinutes: $("recDuration").value,
    minAttendancePercent: $("recMinAttendance").value,
  });
  if (days) params.set("preferredDays", days);

  const wrap = $("recResults");
  wrap.innerHTML = '<p class="muted">Scanning free windows and venues…</p>';
  let data;
  try {
    data = await api(`/api/v1/groups/${state.selectedGroupId}/recommendations?${params}`);
  } catch {
    wrap.innerHTML = "";
    return;
  }

  wrap.innerHTML = "";
  const recs = data.recommendations || [];
  if (!recs.length) {
    wrap.appendChild(el("p", "muted", "No time slots matched your filters. Try lowering the minimum attendance or removing preferred days."));
    return;
  }

  recs.forEach((r) => {
    const card = el("div", "rec-card");
    card.appendChild(el("div", "rec-time", `${r.dayOfWeek} · ${r.startTime} – ${r.endTime} (${r.durationMinutes} min)`));
    const stats = el("div", null);
    stats.innerHTML =
      `<span class="rec-stat">Attendance: <strong>${r.attendanceCount}/${data.totalMembers ?? "?"} (${r.attendancePercent}%)</strong></span>` +
      `<span class="rec-stat">Available: <strong>${(r.availableMembers || []).join(", ") || "—"}</strong></span>`;
    card.appendChild(stats);
    if ((r.membersComingFromClass || []).length) {
      card.appendChild(el("p", "muted", `Coming straight from class: ${r.membersComingFromClass.join(", ")}`));
    }

    card.appendChild(el("h3", null, "Recommended venues"));
    (r.recommendedVenues || []).forEach((v) => {
      const vc = el("div", "venue-card");
      const nameRow = el("div");
      nameRow.appendChild(el("span", "v-name", v.venueName));
      nameRow.appendChild(el("span", "muted", ` · ${v.zone}`));
      // distanceScore below 0 means "no origin class to measure from" — show no fake km
      const pillText = v.distanceScore >= 0
        ? `📍 ${Number(v.distanceScore).toFixed(2)} km`
        : "📍 distance n/a";
      nameRow.appendChild(el("span", "score-pill", pillText));
      vc.appendChild(nameRow);
      // spaceDescription comes from the polymorphic CampusVenue subclasses
      vc.appendChild(el("div", "space-desc", v.spaceDescription || ""));
      vc.appendChild(el("div", "muted", v.justification || ""));
      card.appendChild(vc);

      const pick = el("button", "btn small", "Use this venue");
      pick.addEventListener("click", () => {
        $("meetingDay").value = r.dayOfWeek;
        $("meetingStart").value = r.startTime;
        $("meetingDuration").value = String(r.durationMinutes);
        $("meetingVenueName").value = v.venueName;
        $("meetingVenueLocation").value = v.zone;
        document.querySelector('.tab[data-tab="meeting"]').click();
        toast(`Venue “${v.venueName}” applied to the meeting form`);
      });
      card.appendChild(pick);
    });
    wrap.appendChild(card);
  });
});

/* ============================================================
   TAB 5 — MEETING, AI AGENDA, CALENDAR EXPORT
   ============================================================ */
$("meetingForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  if (!state.selectedGroupId) {
    showError("NO_GROUP_SELECTED", "Create or select a study group first (Groups tab).");
    return;
  }
  const done = withSpinner(e.target.querySelector("button"), "Confirming…");
  try {
    const payload = {
      groupId: state.selectedGroupId,
      dayOfWeek: $("meetingDay").value,
      startTime: $("meetingStart").value,
      durationMinutes: parseInt($("meetingDuration").value, 10),
    };
    const venueName = $("meetingVenueName").value.trim();
    const venueLocation = $("meetingVenueLocation").value.trim();
    if (venueName) payload.venueName = venueName;
    if (venueLocation) payload.venueLocation = venueLocation;

    const m = await api("/api/v1/meetings", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
    });

    hideError();
    state.lastMeetingId = m.meetingId;
    $("meetingResult").classList.remove("hidden");
    $("meetingDetails").textContent = `Meeting ${m.meetingId} confirmed — ${m.start} → ${m.end}`;
    toast("Meeting confirmed!");
  } catch {} finally { done(); }
});

$("downloadIcs").addEventListener("click", () => {
  if (!state.lastMeetingId) return;
  window.open(`${API_BASE}/api/v1/meetings/${state.lastMeetingId}/calendar.ics`, "_blank");
  toast("Downloading .ics calendar file…");
});

$("copyIcsUrl").addEventListener("click", async () => {
  if (!state.lastMeetingId) return;
  const url = `${API_BASE}/api/v1/meetings/${state.lastMeetingId}/calendar.ics`;
  try { await navigator.clipboard.writeText(url); toast("Calendar URL copied"); }
  catch { toast(url); }
});

$("agendaForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  if (!state.lastMeetingId) {
    showError("NO_MEETING_SELECTED", "Confirm a meeting first (left side of this tab).");
    return;
  }
  const done = withSpinner(e.target.querySelector("button"), "ILMU AI is writing the agenda…");
  try {
    const payload = { projectTitle: $("agendaTitle").value.trim() };
    if ($("agendaModule").value.trim()) payload.moduleCode = $("agendaModule").value.trim();
    if ($("agendaNotes").value.trim()) payload.briefNotes = $("agendaNotes").value.trim();
    if ($("agendaPast").value.trim()) payload.pastMeetingSummary = $("agendaPast").value.trim();

    const agenda = await api(`/api/v1/meetings/${state.lastMeetingId}/agenda`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
    });

    hideError();
    const box = $("agendaResult");
    box.classList.remove("hidden");
    box.innerHTML = "";
    box.appendChild(el("h3", null, `📝 ${agenda.meetingTitle || "Meeting Agenda"}`));
    box.appendChild(el("p", "muted", "Generated by ILMU AI"));

    const ag = el("div", "agenda-block");
    (agenda.agenda || []).forEach((item) => {
      const row = el("div", "agenda-item");
      row.appendChild(el("span", "order", String(item.order)));
      const txt = el("div");
      txt.appendChild(el("div", null, item.topic || ""));
      txt.appendChild(el("div", "muted",
        `${item.description || ""} (${item.allocatedMinutes} min)`));
      row.appendChild(txt);
      ag.appendChild(row);
    });
    box.appendChild(ag);

    if ((agenda.actionItems || []).length) {
      box.appendChild(el("h3", null, "✅ Action Items"));
      agenda.actionItems.forEach((ai) => {
        const item = el("div", "action-item");
        // Build with text nodes (not innerHTML) so any literal tags in the AI
        // output are shown as text, never interpreted as HTML.
        const strong = el("strong", null, ai.assignee || "Unassigned");
        item.appendChild(strong);
        item.appendChild(document.createTextNode(
          " — " + (ai.taskDescription || "") +
          (ai.dueDate ? ` (due ${ai.dueDate})` : "")));
        box.appendChild(item);
      });
    }
    toast("Agenda generated!");
  } catch {} finally { done(); }
});

/* ---------- Init ---------- */
checkHealth();
setInterval(checkHealth, 15000);
loadGroups();
