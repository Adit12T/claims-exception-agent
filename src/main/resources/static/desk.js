// Exception Desk UI. No framework and no third-party code. Every value from the API is written with
// textContent (never innerHTML), so claim data cannot inject markup. Credentials live in memory only.
"use strict";

const state = { auth: null, me: null, tab: "queue", selected: null, cases: [] };
const $ = (id) => document.getElementById(id);

function el(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) {
    if (v === undefined || v === null || v === false) continue;
    if (k === "class") node.className = v;
    else if (k === "text") node.textContent = v;
    else if (k.startsWith("on")) node.addEventListener(k.slice(2), v);
    else node.setAttribute(k, v === true ? "" : String(v));
  }
  for (const c of children.flat()) {
    if (c === null || c === undefined || c === false) continue;
    node.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
  return node;
}

class ApiError extends Error {
  constructor(status, body) { super((body && body.error) || ("HTTP " + status)); this.status = status; }
}

async function api(path, { method = "GET", json, text } = {}) {
  const headers = { "Authorization": state.auth, "Accept": "application/json" };
  let body;
  if (json !== undefined) { headers["Content-Type"] = "application/json"; body = JSON.stringify(json); }
  if (text !== undefined) { headers["Content-Type"] = "text/plain"; body = text; }
  const res = await fetch(path, { method, headers, body, credentials: "omit", cache: "no-store" });
  let data = null;
  try { data = await res.json(); } catch (_) { /* empty body */ }
  if (res.status === 401) { signOut("Your sign-in is not valid. Sign in again."); throw new ApiError(401, data); }
  if (!res.ok) throw new ApiError(res.status, data);
  return data;
}

const hasRole = (r) => !!(state.me && state.me.roles.includes("ROLE_" + r));
const money = (n) => Number(n).toLocaleString("en-US", { style: "currency", currency: "USD" });
const words = (s) => String(s || "").toLowerCase().replace(/_/g, " ");
const when = (s) => (s ? new Date(s).toLocaleString() : "");

function toast(message) {
  const t = el("div", { class: "toast", role: "status", text: message });
  document.body.append(t);
  setTimeout(() => t.remove(), 3200);
}

// ---------- sign in ----------

function encodeBasic(user, pass) {
  const bytes = new TextEncoder().encode(user + ":" + pass);
  let bin = "";
  bytes.forEach((b) => { bin += String.fromCharCode(b); });
  return "Basic " + btoa(bin);
}

async function signIn(event) {
  event.preventDefault();
  const user = $("u").value.trim();
  const pass = $("p").value;
  $("signin-error").textContent = "";
  state.auth = encodeBasic(user, pass);
  $("p").value = "";
  try {
    state.me = await api("/me");
  } catch (e) {
    state.auth = null;
    $("signin-error").textContent = e.status === 429 ? "Too many failed sign-ins. Wait a few minutes."
      : "User name or password is not correct.";
    return;
  }
  $("signin").hidden = true;
  $("desk").hidden = false;
  $("who").hidden = false;
  $("user-chip").textContent = state.me.user + " · " + state.me.roles.map((r) => words(r.replace("ROLE_", ""))).join(", ");
  $("run-intake").disabled = !hasRole("ANALYST");
  $("intake-hint").textContent = hasRole("ANALYST") ? "" : "Only the analyst role can submit files.";
  await refresh();
}

function signOut(message) {
  state.auth = null; state.me = null; state.selected = null;
  $("desk").hidden = true; $("who").hidden = true; $("signin").hidden = false;
  $("signin-error").textContent = message || "";
}

// ---------- overview ----------

async function loadKpis() {
  const o = await api("/desk/overview");
  const pct = (x) => Math.round(x * 100) + "%";
  const tiles = [
    ["Waiting for approval", o.byStatus.PENDING_APPROVAL, "needs a second person"],
    ["Escalated", o.byStatus.ESCALATED, "with an adjuster"],
    ["Resolved with no person", pct(o.autoResolvedRate), o.byStatus.AUTO_RESOLVED + " of " + o.cases + " cases"],
    ["Human override rate", pct(o.humanOverrideRate), "proposals turned down"],
    ["Model fallbacks", o.modelFallbacks, "bad or failed model answers"],
    ["Inputs flagged", o.inputsFlagged, "possible prompt injection"],
    ["Audit chain", o.auditIntact ? "Intact" : "Broken", o.auditEntries + " entries, SHA-256", o.auditIntact ? "good" : "bad"],
  ];
  $("kpis").replaceChildren(...tiles.map(([label, value, hint, cls]) =>
    el("div", { class: "kpi " + (cls || "") }, el("div", { class: "label", text: label }),
      el("div", { class: "value", text: value }), el("div", { class: "hint", text: hint }))));
}

// ---------- lists ----------

async function loadList() {
  const list = $("list");
  state.cases = state.tab === "queue" ? await api("/cases/pending") : await api("/cases?limit=100");
  if (!state.cases.length) {
    list.replaceChildren(el("div", { class: "empty",
      text: state.tab === "queue" ? "Nothing waits for approval. Run the sample partner file to create cases." : "No cases yet." }));
    return;
  }
  list.replaceChildren(...state.cases.map((c) => {
    const ex = c.exception;
    return el("button", { class: "item" + (state.selected === c.caseId ? " active" : ""), type: "button",
        onclick: () => openCase(c.caseId) },
      el("div", { class: "top" }, el("span", { class: "mono", text: c.caseId }), el("span", { class: "pill " + c.status, text: words(c.status) })),
      el("div", { class: "top" }, el("span", { class: "pill type", text: words(ex.type) }), el("span", { class: "amount", text: money(ex.amount) })),
      el("div", { class: "sub", text: (ex.providerName || "provider not named") + " · " + ex.serviceDate }));
  }));
}

// ---------- case detail ----------

async function openCase(caseId) {
  state.selected = caseId;
  document.querySelectorAll(".item").forEach((n) => n.classList.toggle("active", n.querySelector(".mono")?.textContent === caseId));
  const [c, evidence, audit] = await Promise.all([
    api("/cases/" + encodeURIComponent(caseId)),
    api("/cases/" + encodeURIComponent(caseId) + "/evidence"),
    api("/cases/" + encodeURIComponent(caseId) + "/audit"),
  ]);
  renderCase(c, evidence, audit);
}

function fact(k, v) {
  return el("div", { class: "fact" }, el("div", { class: "k", text: k }), el("div", { class: "v", text: v || "—" }));
}

function renderCase(c, evidence, audit) {
  const ex = c.exception;
  const p = c.proposal;
  const cited = new Set(p.evidence);
  const conf = el("div", { class: "confidence" }, el("span"));
  conf.firstChild.style.width = Math.round(Math.max(0, Math.min(1, p.confidence)) * 100) + "%";

  const corrections = Object.entries(p.corrections);
  const diff = corrections.length ? el("table", {},
    el("thead", {}, el("tr", {}, el("th", { text: "Field" }), el("th", { text: "On the claim" }), el("th", { text: "Proposed" }))),
    el("tbody", {}, corrections.map(([field, value]) => el("tr", {},
      el("td", { class: "mono", text: field }),
      el("td", {}, el("span", { class: "before", text: ex[field] || "(blank)" })),
      el("td", {}, el("span", { class: "after", text: value })))))) : null;

  const ownCase = state.me && c.createdBy === state.me.user;
  const canDecide = c.status === "PENDING_APPROVAL" && hasRole("APPROVER") && !ownCase;
  const note = el("textarea", { maxlength: "500", placeholder: "Decision note (goes into the audit log)" });
  const decide = (action) => async () => {
    try {
      await api("/cases/" + encodeURIComponent(c.caseId) + "/" + action, { method: "POST", json: { note: note.value } });
      toast(action === "approve" ? "Approved and recorded" : "Rejected and recorded");
      await refresh();
      await openCase(c.caseId);
    } catch (e) {
      toast(e.status === 403 ? "Refused: you submitted this case. A second person must decide." : "Not saved: " + e.message);
    }
  };

  const decision = c.status !== "PENDING_APPROVAL" ? null : el("div", { class: "decide" },
    el("h3", { text: "Decision" }),
    !hasRole("APPROVER") ? el("p", { class: "muted", text: "Only the approver role can decide. Sign in as approver or lead." })
      : ownCase ? el("p", { class: "muted", text: "You submitted this case. Separation of duties: a second person must decide (the server enforces this too)." }) : null,
    note,
    el("div", { class: "row" },
      el("button", { class: "primary", type: "button", disabled: !canDecide, onclick: decide("approve") }, "Approve proposal"),
      el("button", { class: "danger", type: "button", disabled: !canDecide, onclick: decide("reject") }, "Reject proposal")));

  $("detail").replaceChildren(...[
    el("div", { class: "head" },
      el("div", {}, el("h2", { class: "mono", text: c.caseId }),
        el("div", { class: "muted", text: words(ex.type) + " on claim " + ex.claimId + " · submitted by " + c.createdBy + " · " + when(c.createdAt) })),
      el("span", { class: "pill " + c.status, text: words(c.status) })),
    el("div", { class: "facts" },
      fact("Member", ex.memberId), fact("Plan", ex.planId), fact("Provider", ex.providerName),
      fact("Tax id", ex.providerTaxId), fact("NPI", ex.providerNpi), fact("Procedure", ex.procedureCode),
      fact("Service date", ex.serviceDate), fact("Amount", money(ex.amount))),
    el("h3", { text: "Proposal" }),
    el("div", { class: "proposal" },
      el("div", { class: "row spread" },
        el("div", {}, el("strong", { text: words(p.action) }), el("div", { class: "muted", text: "by " + p.resolver + " resolver · route: " + words(c.route) })),
        el("div", {}, el("div", { class: "muted", text: "confidence " + p.confidence }), conf)),
      el("p", { text: p.rationale }),
      diff),
    el("h3", { text: "Policy check" }),
    el("ul", { class: "notes" }, c.policyNotes.map((n) => el("li", { text: n }))),
    el("h3", { text: "Evidence (highlighted = cited by the proposal)" }),
    el("ul", { class: "evidence" }, evidence.map((e) => el("li", { class: cited.has(e.id) ? "cited" : "" },
      el("span", { class: "eid", text: e.id }), e.text))),
    c.decidedBy && c.status !== "AUTO_RESOLVED" ? el("p", { text: "Decided by " + c.decidedBy + (c.decisionNote ? ": " + c.decisionNote : "") }) : null,
    decision,
    el("h3", { text: "Audit trail (hash-chained)" }),
    el("ol", { class: "timeline" }, audit.map((a) => el("li", { class: /FLAGGED|REJECTED|FAILED|REFUSED/.test(a.event) ? "warn" : "" },
      el("div", {}, el("span", { class: "ev", text: a.event }), el("span", { class: "meta", text: "  #" + a.seq + " · " + a.actor + " · " + when(a.at) })),
      el("div", { class: "d", text: a.detail }),
      el("div", { class: "hash", text: "sha256 " + a.hash.slice(0, 16) + "… ← " + a.prevHash.slice(0, 8) + "…" }))))]
    .filter((n) => n !== null && n !== undefined));
}

// ---------- intake ----------

async function runIntake() {
  const text = $("x12").value;
  if (!text.trim()) { toast("Paste a file or load the sample first"); return; }
  $("run-intake").disabled = true;
  try {
    const r = await api("/intake/x12", { method: "POST", text });
    renderIntake(r);
    await loadKpis();
  } catch (e) {
    toast("Intake failed: " + e.message);
  } finally {
    $("run-intake").disabled = !hasRole("ANALYST");
  }
}

function renderIntake(r) {
  const tile = (label, value, hint) => el("div", { class: "kpi" }, el("div", { class: "label", text: label }),
    el("div", { class: "value", text: value }), el("div", { class: "hint", text: hint || "" }));
  const auto = r.exceptions.filter((x) => x.status === "AUTO_RESOLVED").length;
  $("intake-result").replaceChildren(el("div", { class: "card" },
    el("h2", { text: "Intake report" }),
    el("div", { class: "summary" },
      tile("Claims read", r.claimsRead, r.segments + " segments"),
      tile("Clean", r.clean, "no case opened"),
      tile("Exceptions", r.exceptions.length, auto + " resolved with no person"),
      tile("Broken claims", r.errors.length, "reported; rest of file read")),
    el("h3", { text: "Exceptions (select a row to open the case)" }),
    el("table", {}, el("thead", {}, el("tr", {}, ["Claim", "Exception", "Case", "Status", "Route"].map((h) => el("th", { text: h })))),
      el("tbody", {}, r.exceptions.map((x) => el("tr", { class: "clickable", tabindex: "0",
          onclick: () => { selectTab("cases"); openCase(x.caseId); } },
        el("td", { class: "mono", text: x.claimId }), el("td", { text: words(x.type) }), el("td", { class: "mono", text: x.caseId }),
        el("td", {}, el("span", { class: "pill " + x.status, text: words(x.status) })), el("td", { text: words(x.route) }))))),
    r.errors.length ? el("h3", { text: "Broken claims" }) : null,
    r.errors.length ? el("table", {}, el("thead", {}, el("tr", {}, ["Segment", "Claim", "Problem"].map((h) => el("th", { text: h })))),
      el("tbody", {}, r.errors.map((e) => el("tr", {}, el("td", { text: e.segment || "—" }),
        el("td", { class: "mono", text: e.claimId || "—" }), el("td", { text: e.message }))))) : null));
}

async function loadSample() {
  const res = await fetch("/samples/northgate-837.x12", { cache: "no-store" });
  $("x12").value = await res.text();
}

// ---------- tabs ----------

function selectTab(tab) {
  state.tab = tab;
  document.querySelectorAll(".tabs button").forEach((b) => b.setAttribute("aria-selected", String(b.dataset.tab === tab)));
  const intake = tab === "intake";
  $("intake").hidden = !intake;
  document.querySelector(".workspace").hidden = intake;
  if (!intake) loadList().catch(() => {});
}

async function refresh() {
  await Promise.all([loadKpis(), state.tab === "intake" ? null : loadList()]);
}

document.addEventListener("DOMContentLoaded", () => {
  $("signin-form").addEventListener("submit", signIn);
  $("sign-out").addEventListener("click", () => signOut());
  $("run-intake").addEventListener("click", runIntake);
  $("load-sample").addEventListener("click", loadSample);
  document.querySelectorAll(".tabs button").forEach((b) => b.addEventListener("click", () => selectTab(b.dataset.tab)));
});
