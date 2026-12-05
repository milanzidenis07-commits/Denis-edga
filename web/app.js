import { initializeApp } from "https://www.gstatic.com/firebasejs/13.4.0/firebase-app.js";
import {
  getAuth,
  GoogleAuthProvider,
  signInWithPopup,
  signInWithRedirect,
  getRedirectResult,
  signOut,
  onAuthStateChanged
} from "https://www.gstatic.com/firebasejs/13.4.0/firebase-auth.js";
import {
  getFirestore,
  collection,
  doc,
  getDoc,
  getDocs,
  setDoc,
  updateDoc,
  query,
  where,
  limit,
  onSnapshot,
  writeBatch,
  serverTimestamp,
  increment
} from "https://www.gstatic.com/firebasejs/13.4.0/firebase-firestore.js";
import {
  getAI,
  getGenerativeModel,
  GoogleAIBackend
} from "https://www.gstatic.com/firebasejs/13.4.0/firebase-ai.js";
import {
  initializeAppCheck,
  ReCaptchaEnterpriseProvider,
  ReCaptchaV3Provider
} from "https://www.gstatic.com/firebasejs/13.4.0/firebase-app-check.js";

const CONSTANTS = {
  CONTRIBUTION_TZS: 500,
  AIRTEL_LIPA: "327714396",
  TIGO_LIPA: "179212374",
  MERCHANT_NAME: "DENIS MILANZI",
  ADMIN_EMAIL: "milanzidenis07@gmail.com",
  DEFAULT_GROUP_KEY: "LUDT-VIP500-DAR-2026",
  DEFAULT_DATABASE_ID: "ai-studio-android-letusdis-d5a3b699-7e00-44ee-95b9-5d0ba72845e4",
  CHUNK_RAW_BYTES: 330000,
  MAX_CHUNKS: 32,
  MAX_IMAGE_BYTES: 350000,
  MAX_VIDEO_BYTES: 8500000
};

const CATEGORIES = ["Zote", "Biashara", "Teknolojia", "Kilimo", "Elimu & Kazi", "Afya & Maisha", "Jamii"];
const QUICK_AI_PROMPTS = [
  "Nipe mawazo 5 ya biashara ndogo yenye mtaji mdogo",
  "Niandalie mada nzuri ya mjadala kwa jamii leo",
  "Nipe mbinu bora za kilimo cha kisasa",
  "Nifundishe jinsi ya kuokoa pesa kila mwezi"
];

if ("serviceWorker" in navigator) {
  navigator.serviceWorker.register("./sw.js").catch(() => undefined);
}

const el = (id) => document.getElementById(id);

function showToast(msg) {
  const node = el("toast");
  node.textContent = msg;
  node.classList.remove("hidden");
  clearTimeout(showToast._timer);
  showToast._timer = setTimeout(() => node.classList.add("hidden"), 3200);
}

function uint8ToBase64(bytes) {
  let binary = "";
  const sliceSize = 8192;
  for (let i = 0; i < bytes.length; i += sliceSize) {
    const chunk = bytes.subarray(i, i + sliceSize);
    binary += String.fromCharCode.apply(null, chunk);
  }
  return btoa(binary);
}

function base64ToUint8(base64) {
  const binary = atob(base64);
  const len = binary.length;
  const bytes = new Uint8Array(len);
  for (let i = 0; i < len; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

function generateControlNumber(uid) {
  let hash = 0;
  for (let i = 0; i < uid.length; i++) {
    hash = ((hash << 5) - hash + uid.charCodeAt(i)) | 0;
  }
  const digits = String(Math.abs(hash) % 1000000).padStart(6, "0");
  return `99500${digits}`;
}

function randomId(prefix, len = 16) {
  const bytes = new Uint8Array(len);
  crypto.getRandomValues(bytes);
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("").slice(0, len);
  return `${prefix}${hex}`;
}

function formatTs(ts) {
  if (!ts) return "";
  try {
    const d = typeof ts.toDate === "function" ? ts.toDate() : new Date(ts);
    return d.toLocaleTimeString("sw-TZ", { hour: "2-digit", minute: "2-digit" });
  } catch {
    return "";
  }
}

async function compressImageFile(file, maxDim = 1080, maxBytes = CONSTANTS.MAX_IMAGE_BYTES) {
  const bitmap = await createImageBitmap(file);
  const scale = Math.min(1, maxDim / Math.max(bitmap.width, bitmap.height));
  const w = Math.max(1, Math.round(bitmap.width * scale));
  const h = Math.max(1, Math.round(bitmap.height * scale));
  const canvas = document.createElement("canvas");
  canvas.width = w;
  canvas.height = h;
  const ctx = canvas.getContext("2d");
  ctx.drawImage(bitmap, 0, 0, w, h);

  let mainBlob = null;
  for (const q of [0.8, 0.68, 0.56, 0.44, 0.34]) {
    mainBlob = await new Promise((res) => canvas.toBlob(res, "image/jpeg", q));
    if (mainBlob && mainBlob.size <= maxBytes) break;
  }
  const mainBytes = new Uint8Array(await mainBlob.arrayBuffer());

  // Thumbnail <= 320px
  const tScale = Math.min(1, 320 / Math.max(w, h));
  const tw = Math.max(1, Math.round(w * tScale));
  const th = Math.max(1, Math.round(h * tScale));
  const tCanvas = document.createElement("canvas");
  tCanvas.width = tw;
  tCanvas.height = th;
  tCanvas.getContext("2d").drawImage(canvas, 0, 0, tw, th);
  const thumbBlob = await new Promise((res) => tCanvas.toBlob(res, "image/jpeg", 0.55));
  const thumbBytes = new Uint8Array(await thumbBlob.arrayBuffer());

  bitmap.close?.();
  return {
    bytes: mainBytes,
    base64Main: uint8ToBase64(mainBytes),
    thumbnailBase64: uint8ToBase64(thumbBytes),
    mimeType: "image/jpeg"
  };
}

async function prepareVideoFile(file) {
  if (file.size > CONSTANTS.MAX_VIDEO_BYTES) {
    throw new Error("Video ni kubwa sana (zaidi ya 8.5MB). Chagua video fupi ili itumwe kwa haraka.");
  }
  const bytes = new Uint8Array(await file.arrayBuffer());
  if (!bytes.length) throw new Error("Video haina maudhui.");

  let thumbBase64 = "";
  let durationMs = 0;
  try {
    const url = URL.createObjectURL(file);
    const vid = document.createElement("video");
    vid.muted = true;
    vid.playsInline = true;
    vid.src = url;
    await new Promise((resolve, reject) => {
      vid.onloadeddata = () => resolve();
      vid.onerror = () => reject();
      setTimeout(resolve, 2500);
    });
    if (Number.isFinite(vid.duration)) {
      durationMs = Math.round(vid.duration * 1000);
    }
    if (vid.videoWidth > 0 && vid.videoHeight > 0) {
      const scale = Math.min(1, 340 / Math.max(vid.videoWidth, vid.videoHeight));
      const c = document.createElement("canvas");
      c.width = Math.max(1, Math.round(vid.videoWidth * scale));
      c.height = Math.max(1, Math.round(vid.videoHeight * scale));
      c.getContext("2d").drawImage(vid, 0, 0, c.width, c.height);
      const blob = await new Promise((res) => c.toBlob(res, "image/jpeg", 0.55));
      if (blob) thumbBase64 = uint8ToBase64(new Uint8Array(await blob.arrayBuffer()));
    }
    URL.revokeObjectURL(url);
  } catch {
    // Optional thumbnail capture
  }

  return {
    bytes,
    thumbnailBase64: thumbBase64,
    durationMs,
    mimeType: file.type && file.type.startsWith("video/") ? file.type : "video/mp4"
  };
}

const APK_DOWNLOAD_URL =
  "https://github.com/milanzidenis07-commits/Denis-edga/releases/download/latest-apk/let-us-discuss-together.apk";

function isAndroidBrowser() {
  return /Android/i.test(navigator.userAgent || "");
}

function isStandaloneMode() {
  return (
    window.matchMedia?.("(display-mode: standalone)")?.matches ||
    window.navigator.standalone === true
  );
}

function triggerApkDownload() {
  const link = document.createElement("a");
  link.href = APK_DOWNLOAD_URL;
  link.setAttribute("download", "let-us-discuss-together.apk");
  link.rel = "noopener";
  document.body.appendChild(link);
  link.click();
  link.remove();
}

function startWebExperience() {
  el("apk-download-view")?.classList.add("hidden");
  const firebaseConfig = window.LUDT_FIREBASE_CONFIG;
  if (!firebaseConfig || !firebaseConfig.apiKey || !firebaseConfig.projectId) {
    el("config-missing-view").classList.remove("hidden");
  } else {
    bootstrapApp(firebaseConfig);
  }
}

const urlParams = new URLSearchParams(window.location.search);
const forceWeb = urlParams.get("web") === "1" || sessionStorage.getItem("ludt_use_web") === "1";
const shouldAutoDownloadApk = isAndroidBrowser() && !isStandaloneMode() && !forceWeb;

if (shouldAutoDownloadApk) {
  el("apk-download-view").classList.remove("hidden");
  setTimeout(triggerApkDownload, 250);
  el("continue-web-btn").addEventListener("click", () => {
    sessionStorage.setItem("ludt_use_web", "1");
    startWebExperience();
  });
} else {
  startWebExperience();
}

function bootstrapApp(config) {
  const app = initializeApp(config);
  if (config.recaptchaEnterpriseSiteKey) {
    initializeAppCheck(app, {
      provider: new ReCaptchaEnterpriseProvider(config.recaptchaEnterpriseSiteKey),
      isTokenAutoRefreshEnabled: true
    });
  } else if (config.recaptchaSiteKey) {
    initializeAppCheck(app, {
      provider: new ReCaptchaV3Provider(config.recaptchaSiteKey),
      isTokenAutoRefreshEnabled: true
    });
  }
  const auth = getAuth(app);
  const db = getFirestore(app, config.databaseId || CONSTANTS.DEFAULT_DATABASE_ID);
  const ai = getAI(app, { backend: new GoogleAIBackend() });

  const state = {
    user: null,
    isAdmin: false,
    membership: null,
    topics: [],
    selectedCategory: "Zote",
    activeTab: "topics",
    activeTopic: null,
    replyTarget: null,
    pendingMedia: null,
    userPayments: [],
    adminPayments: [],
    aiHistory: [],
    aiMessages: [],
    aiBusy: false,
    aiPendingImage: null,
    unsubs: [],
    topicMsgUnsub: null,
    mediaCache: new Map()
  };

  function clearAllListeners() {
    state.unsubs.forEach((fn) => { try { fn(); } catch {} });
    state.unsubs = [];
    if (state.topicMsgUnsub) {
      try { state.topicMsgUnsub(); } catch {}
      state.topicMsgUnsub = null;
    }
  }

  function hasAccess() {
    if (state.isAdmin) return true;
    const m = state.membership;
    return Boolean(m && m.status === "active" && (m.groupKey || "").length >= 12);
  }

  function switchTab(tab) {
    state.activeTab = tab;
    ["topics", "denis-ai", "payment", "admin"].forEach((t) => {
      el(`tab-${t}`).classList.toggle("hidden", t !== tab);
    });
    document.querySelectorAll(".nav-item").forEach((btn) => {
      btn.classList.toggle("active", btn.dataset.tab === tab);
    });
    el("create-topic-fab").classList.toggle("hidden", !(tab === "topics" && hasAccess()));
  }

  function renderHeader() {
    const name = state.user?.displayName || "Mwanachama";
    el("user-name-label").textContent = name;
    const badge = el("access-badge");
    if (hasAccess()) {
      badge.textContent = "VIP 500 ✓";
      badge.classList.add("vip");
    } else {
      badge.textContent = "Lipia TZS 500";
      badge.classList.remove("vip");
    }
    el("locked-banner").classList.toggle("hidden", hasAccess());
    el("nav-admin-btn").classList.toggle("hidden", !state.isAdmin);
    el("create-topic-fab").classList.toggle("hidden", !(state.activeTab === "topics" && hasAccess()));
  }

  function renderCategoryChips() {
    const row = el("category-chips");
    row.textContent = "";
    CATEGORIES.forEach((cat) => {
      const b = document.createElement("button");
      b.type = "button";
      b.className = `chip ${state.selectedCategory === cat ? "active" : ""}`;
      b.textContent = cat;
      b.addEventListener("click", () => {
        state.selectedCategory = cat;
        renderCategoryChips();
        renderTopics();
      });
      row.appendChild(b);
    });
  }

  function renderTopics() {
    const container = el("topics-list");
    container.textContent = "";
    const filtered = state.selectedCategory === "Zote"
      ? state.topics
      : state.topics.filter((t) => t.category === state.selectedCategory);

    if (!filtered.length) {
      const empty = document.createElement("div");
      empty.className = "card";
      empty.style.textAlign = "center";
      const p = document.createElement("p");
      p.textContent = hasAccess()
        ? "Hakuna mada hapa bado. Bonyeza kitufe cha + kuanzisha mada mpya."
        : "Hakuna mada hapa bado. Lipia TZS 500 kufungua majadiliano.";
      empty.appendChild(p);
      container.appendChild(empty);
      return;
    }

    const ok = hasAccess();
    filtered.forEach((topic) => {
      const card = document.createElement("div");
      card.className = "card topic-card";
      card.addEventListener("click", () => {
        if (ok) openTopic(topic);
        else {
          showToast("Lipia TZS 500 kufungua mjadala huu.");
          switchTab("payment");
        }
      });

      const meta = document.createElement("div");
      meta.className = "topic-meta";
      const tag = document.createElement("span");
      tag.className = "category-tag";
      tag.textContent = topic.category || "Jamii";
      const count = document.createElement("span");
      count.style.fontSize = "0.78rem";
      count.style.fontWeight = "700";
      count.style.color = ok ? "var(--verified-green)" : "var(--gold-amber)";
      count.textContent = ok ? `${topic.messageCount || 0} maoni` : "🔒 TZS 500";
      meta.append(tag, count);

      const title = document.createElement("h3");
      title.className = "topic-title";
      title.textContent = topic.title || "";

      const desc = document.createElement("p");
      desc.className = "topic-desc";
      desc.textContent = topic.description || "";

      card.append(meta, title, desc);

      if (ok && topic.lastMessagePreview) {
        const prev = document.createElement("div");
        prev.className = "topic-preview";
        prev.textContent = topic.lastMessagePreview;
        card.appendChild(prev);
      }
      container.appendChild(card);
    });
  }

  function renderPaymentTab() {
    const m = state.membership;
    const ctrl = m?.controlNumber || generateControlNumber(state.user.uid);
    el("user-control-number").textContent = ctrl;
    el("copy-ctrl-btn").dataset.copy = ctrl;

    const statusCard = el("payment-status-card");
    statusCard.textContent = "";
    const h = document.createElement("h3");
    h.style.margin = "0 0 6px";
    const p = document.createElement("p");
    p.style.margin = "0";
    p.style.fontSize = "0.88rem";
    p.style.color = "var(--muted)";

    if (hasAccess()) {
      h.textContent = "Akaunti Yako Imewezeshwa (VIP 500 ✓)";
      h.style.color = "var(--verified-green)";
      p.textContent = "Una uwezo kamili wa kushiriki mada, kutuma picha, video, na maoni.";
    } else if (m?.status === "code_ready") {
      h.textContent = "Malipo Yamethibitishwa • Weka Join Code";
      h.style.color = "var(--verified-green)";
      p.textContent = "Tumia Join Code hapa chini kufungua mijadala mara moja.";
    } else if (m?.status === "pending") {
      h.textContent = "Muamala Unasubiri Uthibitisho";
      h.style.color = "var(--gold-amber)";
      p.textContent = `Kumbukumbu: ${m.lastReference || "-"}. Admin akithibitisha utapata Join Code.`;
    } else {
      h.textContent = "Mchango wa Kujiunga: TZS 500";
      p.textContent = "Lipia TZS 500 kupitia Airtel, Tigo, au Control Number yako kisha tuma muamala hapa.";
    }
    statusCard.append(h, p);

    const joinCard = el("join-code-card");
    if (m && m.status === "code_ready" && m.joinCode) {
      joinCard.classList.remove("hidden");
      el("join-code-hint").textContent = `Join Code yako ni: ${m.joinCode}`;
      if (!el("join-code-input").value) el("join-code-input").value = m.joinCode;
    } else {
      joinCard.classList.add("hidden");
    }

    const hist = el("user-payments-history");
    hist.textContent = "";
    if (state.userPayments.length) {
      const card = document.createElement("div");
      card.className = "card";
      const hh = document.createElement("h3");
      hh.style.margin = "0 0 10px";
      hh.style.fontSize = "0.98rem";
      hh.textContent = "Historia ya Miamala Yako";
      card.appendChild(hh);
      state.userPayments.forEach((req) => {
        const row = document.createElement("div");
        row.style.padding = "8px 0";
        row.style.borderBottom = "1px solid var(--hairline)";
        const top = document.createElement("div");
        top.style.fontWeight = "700";
        top.style.fontSize = "0.88rem";
        top.textContent = `${req.transactionRef} • ${req.status.toUpperCase()}`;
        const sub = document.createElement("div");
        sub.style.fontSize = "0.8rem";
        sub.style.color = "var(--muted)";
        sub.textContent = req.reviewerNote || `TZS ${req.amountTzs} kupitia ${req.channel}`;
        row.append(top, sub);
        card.appendChild(row);
      });
      hist.appendChild(card);
    }
  }

  function renderAdminTab() {
    if (!state.isAdmin) return;
    const list = el("admin-payments-list");
    list.textContent = "";
    if (!state.adminPayments.length) {
      const empty = document.createElement("div");
      empty.className = "card";
      empty.textContent = "Hakuna maombi ya malipo bado.";
      list.appendChild(empty);
      return;
    }
    state.adminPayments.forEach((req) => {
      const card = document.createElement("div");
      card.className = "card";
      const title = document.createElement("div");
      title.style.fontWeight = "700";
      title.textContent = `${req.userName} (${req.phoneNumber})`;
      const meta = document.createElement("div");
      meta.style.fontSize = "0.84rem";
      meta.style.color = "var(--muted)";
      meta.style.margin = "4px 0 8px";
      meta.textContent = `Ref: ${req.transactionRef} • ${req.channel} • Hali: ${req.status}`;
      card.append(title, meta);

      if (req.status === "pending") {
        const actions = document.createElement("div");
        actions.style.display = "flex";
        actions.style.gap = "8px";
        const okBtn = document.createElement("button");
        okBtn.type = "button";
        okBtn.className = "btn-gold";
        okBtn.textContent = "Thibitisha & Toa Code";
        okBtn.addEventListener("click", () => reviewPayment(req, true));

        const rejBtn = document.createElement("button");
        rejBtn.type = "button";
        rejBtn.className = "btn-danger";
        rejBtn.textContent = "Kataa";
        rejBtn.addEventListener("click", () => reviewPayment(req, false));
        actions.append(okBtn, rejBtn);
        card.appendChild(actions);
      } else if (req.reviewerNote) {
        const note = document.createElement("div");
        note.style.fontSize = "0.82rem";
        note.style.color = "var(--verified-green)";
        note.textContent = req.reviewerNote;
        card.appendChild(note);
      }
      list.appendChild(card);
    });
  }

  async function ensureMembershipInitialized() {
    const uid = state.user.uid;
    const cleanName = (state.user.displayName || "Mwanachama").trim().slice(0, 60) || "Mwanachama";
    const ctrl = generateControlNumber(uid);

    if (state.isAdmin) {
      const settingsRef = doc(db, "app_settings", "group_access");
      const settingsSnap = await getDoc(settingsRef);
      let groupKey = CONSTANTS.DEFAULT_GROUP_KEY;
      if (settingsSnap.exists()) {
        const existingKey = settingsSnap.data()?.groupKey || "";
        if (existingKey.length >= 12) groupKey = existingKey;
      } else {
        await setDoc(settingsRef, {
          groupKey,
          feeTzs: CONSTANTS.CONTRIBUTION_TZS,
          airtelLipaNumber: CONSTANTS.AIRTEL_LIPA,
          tigoLipaNumber: CONSTANTS.TIGO_LIPA,
          merchantName: CONSTANTS.MERCHANT_NAME,
          updatedAt: serverTimestamp()
        });
      }

      const memRef = doc(db, "memberships", uid);
      const memSnap = await getDoc(memRef);
      if (!memSnap.exists()) {
        await setDoc(memRef, {
          userId: uid,
          displayName: cleanName,
          controlNumber: ctrl,
          status: "active",
          amountTzs: CONSTANTS.CONTRIBUTION_TZS,
          paymentChannel: "control_number",
          lastReference: "ADMIN-ACCESS",
          groupKey,
          joinCode: "LUDT-ADMIN-VIP",
          verifiedBy: "admin",
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        });
      }
    } else {
      const memRef = doc(db, "memberships", uid);
      const memSnap = await getDoc(memRef);
      if (!memSnap.exists()) {
        await setDoc(memRef, {
          userId: uid,
          displayName: cleanName,
          controlNumber: ctrl,
          status: "unpaid",
          amountTzs: 0,
          paymentChannel: "",
          lastReference: "",
          groupKey: "",
          joinCode: "",
          verifiedBy: "",
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        });
      }
    }
  }

  function startListeners() {
    clearAllListeners();
    const uid = state.user.uid;

    state.unsubs.push(
      onSnapshot(doc(db, "memberships", uid), (snap) => {
        state.membership = snap.exists() ? { id: snap.id, ...snap.data() } : null;
        renderHeader();
        renderTopics();
        renderPaymentTab();
      })
    );

    state.unsubs.push(
      onSnapshot(
        query(collection(db, "topics"), where("visibility", "==", "active")),
        (snap) => {
          state.topics = snap.docs
            .map((d) => ({ id: d.id, ...d.data() }))
            .sort((a, b) => (b.updatedAt?.seconds || 0) - (a.updatedAt?.seconds || 0));
          renderTopics();
        }
      )
    );

    state.unsubs.push(
      onSnapshot(
        query(collection(db, "payment_requests"), where("userId", "==", uid)),
        (snap) => {
          state.userPayments = snap.docs
            .map((d) => ({ id: d.id, ...d.data() }))
            .sort((a, b) => (b.createdAt?.seconds || 0) - (a.createdAt?.seconds || 0));
          renderPaymentTab();
        }
      )
    );

    if (state.isAdmin) {
      state.unsubs.push(
        onSnapshot(collection(db, "payment_requests"), (snap) => {
          state.adminPayments = snap.docs
            .map((d) => ({ id: d.id, ...d.data() }))
            .sort((a, b) => (b.createdAt?.seconds || 0) - (a.createdAt?.seconds || 0));
          renderAdminTab();
        })
      );
    }
  }

  async function reviewPayment(req, approve) {
    try {
      const code = "LUDT-" + randomId("", 6).toUpperCase();
      const note = approve
        ? `Join Code: ${code} • Malipo ya TZS 500 yamethibitishwa`
        : "Muamala haujathibitika. Tafadhali hakiki namba ya muamala.";
      const settingsSnap = await getDoc(doc(db, "app_settings", "group_access"));
      const groupKey = settingsSnap.data()?.groupKey || CONSTANTS.DEFAULT_GROUP_KEY;

      const batch = writeBatch(db);
      batch.update(doc(db, "payment_requests", req.id), {
        status: approve ? "verified" : "rejected",
        reviewerNote: note,
        updatedAt: serverTimestamp()
      });
      if (approve) {
        batch.update(doc(db, "memberships", req.userId), {
          status: "code_ready",
          amountTzs: CONSTANTS.CONTRIBUTION_TZS,
          groupKey,
          joinCode: code,
          verifiedBy: "admin",
          updatedAt: serverTimestamp()
        });
      } else {
        batch.update(doc(db, "memberships", req.userId), {
          status: "unpaid",
          amountTzs: 0,
          groupKey: "",
          joinCode: "",
          verifiedBy: "",
          updatedAt: serverTimestamp()
        });
      }
      await batch.commit();
      showToast(approve ? `Imethibitishwa (${code})` : "Ombi limekataliwa.");
    } catch (err) {
      showToast(err.message || "Imeshindikana kuthibitisha.");
    }
  }

  function openTopic(topic) {
    state.activeTopic = topic;
    state.replyTarget = null;
    state.pendingMedia = null;
    el("chat-reply-banner").classList.add("hidden");
    el("chat-media-banner").classList.add("hidden");
    el("chat-topic-title").textContent = topic.title || "Mada";
    el("chat-topic-sub").textContent = `${topic.category || "Jamii"} • Picha, Video & Maoni`;
    el("topic-chat-overlay").classList.remove("hidden");

    if (state.topicMsgUnsub) {
      try { state.topicMsgUnsub(); } catch {}
    }

    const colRef = collection(db, "topics", topic.id, "messages");
    const groupKey = state.membership?.groupKey || CONSTANTS.DEFAULT_GROUP_KEY;
    const q = state.isAdmin ? colRef : query(colRef, where("groupKey", "==", groupKey));

    state.topicMsgUnsub = onSnapshot(q, (snap) => {
      const msgs = snap.docs
        .map((d) => ({ id: d.id, ...d.data() }))
        .sort((a, b) => (a.createdAt?.seconds || Number.MAX_SAFE_INTEGER) - (b.createdAt?.seconds || Number.MAX_SAFE_INTEGER));
      renderTopicMessages(msgs);
    });
  }

  function renderTopicMessages(msgs) {
    const list = el("topic-messages-list");
    list.textContent = "";

    const descCard = document.createElement("div");
    descCard.className = "card";
    descCard.style.padding = "11px 13px";
    descCard.style.marginBottom = "4px";
    descCard.style.fontSize = "0.84rem";
    descCard.textContent = state.activeTopic?.description || "";
    list.appendChild(descCard);

    msgs.forEach((msg) => {
      const isMine = msg.senderId === state.user.uid;
      const row = document.createElement("div");
      row.className = `bubble-row ${isMine ? "mine" : ""}`;

      const bubble = document.createElement("div");
      bubble.className = `bubble ${isMine ? "mine" : ""}`;

      const hdr = document.createElement("div");
      hdr.className = "bubble-header";
      const sender = document.createElement("span");
      sender.className = "bubble-sender";
      sender.textContent = isMine ? "Wewe" : (msg.senderName || "Mwanachama");
      const tm = document.createElement("span");
      tm.className = "bubble-time";
      tm.textContent = formatTs(msg.createdAt);
      hdr.append(sender, tm);
      bubble.appendChild(hdr);

      if (msg.replyToSnippet) {
        const rep = document.createElement("div");
        rep.className = "bubble-reply";
        const rs = document.createElement("strong");
        rs.textContent = msg.replyToSender || "";
        const rt = document.createElement("div");
        rt.textContent = msg.replyToSnippet;
        rep.append(rs, rt);
        bubble.appendChild(rep);
      }

      if (msg.mediaType === "image" || msg.mediaType === "video") {
        const wrap = document.createElement("div");
        wrap.className = "bubble-media-wrap";
        if (msg.mediaThumbnailBase64) {
          const img = document.createElement("img");
          img.src = `data:image/jpeg;base64,${msg.mediaThumbnailBase64}`;
          img.alt = msg.mediaType === "video" ? "Video" : "Picha";
          wrap.appendChild(img);
        } else {
          const placeholder = document.createElement("div");
          placeholder.style.padding = "32px";
          placeholder.style.color = "#fff";
          placeholder.style.textAlign = "center";
          placeholder.textContent = msg.mediaType === "video" ? "▶ Fungua Video" : "🖼️ Fungua Picha";
          wrap.appendChild(placeholder);
        }
        if (msg.mediaType === "video") {
          const badge = document.createElement("div");
          badge.className = "video-badge";
          badge.textContent = "▶";
          wrap.appendChild(badge);
        }
        wrap.addEventListener("click", () => openMediaViewer(msg));
        bubble.appendChild(wrap);
      }

      if (msg.text) {
        const body = document.createElement("div");
        body.style.whiteSpace = "pre-wrap";
        body.textContent = msg.text;
        bubble.appendChild(body);
      }

      const actions = document.createElement("div");
      actions.className = "bubble-actions";
      const replyBtn = document.createElement("button");
      replyBtn.type = "button";
      replyBtn.className = "bubble-action-btn";
      replyBtn.textContent = "↩ Jibu";
      replyBtn.addEventListener("click", () => {
        state.replyTarget = msg;
        const snippet = msg.text || (msg.mediaType === "video" ? "[Video]" : "[Picha]");
        el("chat-reply-text").textContent = `Unajibu kwa ${msg.senderName}: ${snippet.slice(0, 60)}`;
        el("chat-reply-banner").classList.remove("hidden");
      });

      const likeBtn = document.createElement("button");
      likeBtn.type = "button";
      likeBtn.className = "bubble-action-btn";
      likeBtn.textContent = `👍 ${msg.likeCount || 0}`;
      likeBtn.addEventListener("click", async () => {
        try {
          await updateDoc(doc(db, "topics", state.activeTopic.id, "messages", msg.id), {
            likeCount: increment(1),
            updatedAt: serverTimestamp()
          });
        } catch (err) {
          showToast(err.message || "Imeshindikana.");
        }
      });

      actions.append(replyBtn, likeBtn);
      bubble.appendChild(actions);
      row.appendChild(bubble);
      list.appendChild(row);
    });

    list.scrollTop = list.scrollHeight;
  }

  async function openMediaViewer(msg) {
    const modal = el("media-viewer-modal");
    const body = el("media-viewer-body");
    el("media-viewer-sender").textContent = msg.senderName || "Media";
    el("media-viewer-caption").textContent = msg.text || "";
    body.textContent = "Inapakia faili...";
    modal.classList.remove("hidden");

    try {
      let url = state.mediaCache.get(msg.mediaId);
      if (!url) {
        const groupKey = state.membership?.groupKey || CONSTANTS.DEFAULT_GROUP_KEY;
        const chunksRef = collection(db, "media_blobs", msg.mediaId, "chunks");
        const q = state.isAdmin ? chunksRef : query(chunksRef, where("groupKey", "==", groupKey));
        const snap = await getDocs(q);
        if (snap.empty) throw new Error("Faili halikupatikana.");
        const ordered = snap.docs
          .map((d) => d.data())
          .sort((a, b) => (a.index || 0) - (b.index || 0));
        const byteArrays = ordered.map((c) => base64ToUint8(c.dataBase64));
        const total = byteArrays.reduce((acc, a) => acc + a.length, 0);
        const merged = new Uint8Array(total);
        let offset = 0;
        byteArrays.forEach((arr) => {
          merged.set(arr, offset);
          offset += arr.length;
        });
        const blob = new Blob([merged], { type: msg.mediaMimeType || (msg.mediaType === "video" ? "video/mp4" : "image/jpeg") });
        url = URL.createObjectURL(blob);
        state.mediaCache.set(msg.mediaId, url);
      }

      body.textContent = "";
      if (msg.mediaType === "video") {
        const video = document.createElement("video");
        video.src = url;
        video.controls = true;
        video.playsInline = true;
        video.autoplay = true;
        body.appendChild(video);
      } else {
        const img = document.createElement("img");
        img.src = url;
        img.alt = msg.text || "Picha";
        body.appendChild(img);
      }
    } catch (err) {
      body.textContent = err.message || "Imeshindikana kupakia faili.";
    }
  }

  async function sendTopicMessage() {
    if (!state.activeTopic) return;
    const input = el("chat-input");
    const cleanText = input.value.trim();
    const media = state.pendingMedia;
    if (!cleanText && !media) return;

    const btn = el("chat-send-btn");
    btn.disabled = true;
    try {
      const uid = state.user.uid;
      const senderName = (state.user.displayName || "Mwanachama").trim().slice(0, 60) || "Mwanachama";
      const groupKey = state.membership?.groupKey || CONSTANTS.DEFAULT_GROUP_KEY;

      let mediaId = "";
      let mediaType = "none";
      let mediaMimeType = "";
      let mediaThumbnailBase64 = "";
      let mediaDurationMs = 0;
      let mediaChunkCount = 0;

      if (media) {
        const chunks = [];
        for (let off = 0; off < media.bytes.length; off += CONSTANTS.CHUNK_RAW_BYTES) {
          chunks.push(uint8ToBase64(media.bytes.subarray(off, off + CONSTANTS.CHUNK_RAW_BYTES)));
        }
        if (chunks.length < 1 || chunks.length > CONSTANTS.MAX_CHUNKS) {
          throw new Error("Faili ni kubwa sana. Chagua picha au video fupi zaidi.");
        }
        mediaId = randomId("med_", 16);
        mediaType = media.mediaType;
        mediaMimeType = media.mimeType;
        mediaThumbnailBase64 = media.thumbnailBase64 || "";
        mediaDurationMs = media.durationMs || 0;
        mediaChunkCount = chunks.length;

        await setDoc(doc(db, "media_blobs", mediaId), {
          uploaderId: uid,
          topicId: state.activeTopic.id,
          groupKey,
          mediaType,
          mimeType: mediaMimeType,
          chunkCount: mediaChunkCount,
          byteSize: media.bytes.length,
          createdAt: serverTimestamp()
        });

        for (let i = 0; i < chunks.length; i += 8) {
          const batch = writeBatch(db);
          chunks.slice(i, i + 8).forEach((b64, localIdx) => {
            const idx = i + localIdx;
            batch.set(doc(db, "media_blobs", mediaId, "chunks", `chunk_${idx}`), {
              index: idx,
              uploaderId: uid,
              groupKey,
              dataBase64: b64,
              createdAt: serverTimestamp()
            });
          });
          await batch.commit();
        }
      }

      const mediaTag = mediaType === "image" ? "[Picha]" : mediaType === "video" ? "[Video]" : "";
      const previewBody = [mediaTag, cleanText].filter(Boolean).join(" ").slice(0, 90);
      const preview = `${senderName}: ${previewBody}`.slice(0, 140);

      const batch = writeBatch(db);
      const msgRef = doc(collection(db, "topics", state.activeTopic.id, "messages"));
      batch.set(msgRef, {
        topicId: state.activeTopic.id,
        senderId: uid,
        senderName,
        text: cleanText,
        replyToSender: state.replyTarget?.senderName || "",
        replyToSnippet: (state.replyTarget?.text || (state.replyTarget?.mediaType === "video" ? "[Video]" : state.replyTarget?.mediaType === "image" ? "[Picha]" : "")).slice(0, 100),
        groupKey,
        likeCount: 0,
        mediaType,
        mediaId,
        mediaMimeType,
        mediaThumbnailBase64,
        mediaDurationMs,
        mediaChunkCount,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      });
      batch.update(doc(db, "topics", state.activeTopic.id), {
        messageCount: increment(1),
        lastMessagePreview: preview,
        updatedAt: serverTimestamp()
      });
      await batch.commit();

      input.value = "";
      state.replyTarget = null;
      state.pendingMedia = null;
      el("chat-reply-banner").classList.add("hidden");
      el("chat-media-banner").classList.add("hidden");
    } catch (err) {
      showToast(err.message || "Imeshindikana kutuma ujumbe.");
    } finally {
      btn.disabled = false;
    }
  }

  // --- DENIS CHATBOT (Firebase AI Logic) ---
  function getDenisModel(modelName) {
    const userName = state.user?.displayName || "Mwanachama";
    return getGenerativeModel(ai, {
      model: modelName,
      systemInstruction: `Wewe ni Denis Chatbot, msaidizi mahiri wa AI (kama Meta AI) ndani ya jukwaa la "Let Us Discuss Together". Jina lako rasmi ni "Denis Chatbot". Mtumiaji ni ${userName}. Jibu kwa Kiswahili sanifu na chepesi kwa default (au Kiingereza ikiwa ameuliza kwa Kiingereza). Wasaidie wanachama mawazo ya biashara, kilimo, teknolojia, mada za mijadala, na kuchambua picha.`
    });
  }

  function renderAiMessages() {
    const list = el("ai-messages");
    list.textContent = "";
    el("ai-reset-btn").classList.toggle("hidden", state.aiMessages.length === 0);

    if (!state.aiMessages.length) {
      const wrap = document.createElement("div");
      wrap.className = "ai-welcome";

      const ring = document.createElement("span");
      ring.className = "denis-ring large animated";
      const inner = document.createElement("span");
      inner.className = "denis-ring-inner";
      inner.textContent = "✦";
      ring.appendChild(inner);

      const h = document.createElement("h3");
      h.style.margin = "14px 0 6px";
      h.textContent = `Habari ${state.user?.displayName || "Mwanachama"}! Mimi ni Denis Chatbot`;

      const p = document.createElement("p");
      p.style.margin = "0";
      p.style.color = "var(--muted)";
      p.style.fontSize = "0.88rem";
      p.textContent = "Uliza swali lolote kwa Kiswahili au Kiingereza, au ambatanisha picha nikuchambulie.";

      const promptsDiv = document.createElement("div");
      promptsDiv.className = "ai-prompts";
      QUICK_AI_PROMPTS.forEach((prompt) => {
        const chip = document.createElement("button");
        chip.type = "button";
        chip.className = "ai-prompt-chip";
        chip.textContent = prompt;
        chip.addEventListener("click", () => sendAiMessage(prompt));
        promptsDiv.appendChild(chip);
      });

      wrap.append(ring, h, p, promptsDiv);
      list.appendChild(wrap);
      return;
    }

    state.aiMessages.forEach((msg) => {
      const row = document.createElement("div");
      row.className = `bubble-row ${msg.isUser ? "mine" : ""}`;
      const bubble = document.createElement("div");
      bubble.className = `bubble ${msg.isUser ? "mine" : ""}`;

      if (!msg.isUser) {
        const hdr = document.createElement("div");
        hdr.className = "bubble-header";
        const left = document.createElement("div");
        left.style.display = "flex";
        left.style.alignItems = "center";
        left.style.gap = "6px";
        const ring = document.createElement("span");
        ring.className = `denis-ring ${msg.streaming ? "animated" : ""}`;
        ring.style.width = "18px";
        ring.style.height = "18px";
        const inner = document.createElement("span");
        inner.className = "denis-ring-inner";
        inner.style.fontSize = "0.55rem";
        inner.textContent = "✦";
        ring.appendChild(inner);
        const label = document.createElement("strong");
        label.style.color = "var(--emerald-deep)";
        label.textContent = "Denis Chatbot";
        left.append(ring, label);
        hdr.appendChild(left);

        if (!msg.streaming && msg.text) {
          const cp = document.createElement("button");
          cp.type = "button";
          cp.className = "bubble-action-btn";
          cp.textContent = "Nakili";
          cp.addEventListener("click", () => {
            navigator.clipboard?.writeText(msg.text);
            showToast("Jibu la Denis Chatbot limenakiliwa.");
          });
          hdr.appendChild(cp);
        }
        bubble.appendChild(hdr);
      }

      if (msg.imageDataUrl) {
        const img = document.createElement("img");
        img.src = msg.imageDataUrl;
        img.alt = "Picha";
        img.style.width = "100%";
        img.style.maxHeight = "200px";
        img.style.objectFit = "cover";
        img.style.borderRadius = "12px";
        img.style.marginBottom = "6px";
        bubble.appendChild(img);
      }

      const body = document.createElement("div");
      body.style.whiteSpace = "pre-wrap";
      body.textContent = msg.text + (msg.streaming ? " ▍" : "");
      bubble.appendChild(body);

      row.appendChild(bubble);
      list.appendChild(row);
    });
    list.scrollTop = list.scrollHeight;
  }

  async function runAiWithTimeout(modelName, parts, timeoutMs, onDelta) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(new Error("Muda wa kusubiri jibu umeisha.")), timeoutMs);
    try {
      const model = getDenisModel(modelName);
      const chat = model.startChat({ history: state.aiHistory.slice() });
      const resultStream = await chat.sendMessageStream(parts);
      let fullText = "";
      for await (const chunk of resultStream.stream) {
        if (controller.signal.aborted) throw new Error("Muda wa kusubiri jibu umeisha.");
        const delta = chunk.text();
        if (delta) {
          fullText += delta;
          onDelta(fullText);
        }
      }
      return fullText;
    } finally {
      clearTimeout(timer);
    }
  }

  async function sendAiMessage(overrideText) {
    if (state.aiBusy) return;
    const input = el("ai-input");
    const raw = (overrideText !== undefined ? overrideText : input.value).trim();
    const img = state.aiPendingImage;
    if (!raw && !img) return;

    const promptText = raw || "Chambua picha hii na unielezee kwa Kiswahili.";
    if (overrideText === undefined) input.value = "";
    state.aiPendingImage = null;
    el("ai-image-preview-bar").classList.add("hidden");
    el("ai-error-box").classList.add("hidden");

    state.aiMessages.push({
      id: randomId("u_", 8),
      isUser: true,
      text: promptText,
      imageDataUrl: img?.dataUrl || null,
      streaming: false
    });

    const botMsg = {
      id: randomId("ai_", 8),
      isUser: false,
      text: "Denis Chatbot anafikiria...",
      streaming: true
    };
    state.aiMessages.push(botMsg);
    state.aiBusy = true;
    el("ai-send-btn").disabled = true;
    el("ai-subtitle").textContent = "Anaandika jibu...";
    renderAiMessages();

    const parts = [];
    if (img) {
      parts.push({ inlineData: { data: img.base64Main, mimeType: "image/jpeg" } });
    }
    parts.push(promptText);

    try {
      let reply = "";
      try {
        reply = await runAiWithTimeout("gemini-4-hydrogen", parts, 25000, (partial) => {
          botMsg.text = partial;
          renderAiMessages();
        });
      } catch (primaryErr) {
        const msgLower = String(primaryErr?.message || "").toLowerCase();
        if (msgLower.includes("401") || msgLower.includes("403") || msgLower.includes("app check") || msgLower.includes("400")) {
          throw primaryErr;
        }
        botMsg.text = "Denis Chatbot anafikiria...";
        renderAiMessages();
        reply = await runAiWithTimeout("gemini-3.5-flash-lite", parts, 35000, (partial) => {
          botMsg.text = partial;
          renderAiMessages();
        });
      }

      if (!reply.trim()) throw new Error("Denis Chatbot hakurudisha jibu. Jaribu tena.");
      botMsg.text = reply;
      botMsg.streaming = false;

      const userParts = img
        ? [{ inlineData: { data: img.base64Main, mimeType: "image/jpeg" } }, { text: promptText }]
        : [{ text: promptText }];
      state.aiHistory.push({ role: "user", parts: userParts });
      state.aiHistory.push({ role: "model", parts: [{ text: reply }] });
    } catch (err) {
      state.aiMessages = state.aiMessages.filter((m) => m.id !== botMsg.id);
      const errBox = el("ai-error-box");
      const rawMsg = err?.message || "Imeshindikana kuwasiliana na Denis Chatbot.";
      if (rawMsg.toLowerCase().includes("app check")) {
        errBox.textContent = `${rawMsg} — Kidokezo: Kwenye Firebase Console (App Check → APIs → Firebase AI Logic), weka Unenforce kwa Web au weka Web reCAPTCHA Site Key kwenye WEB_FIREBASE_CONFIG.`;
      } else {
        errBox.textContent = rawMsg;
      }
      errBox.classList.remove("hidden");
    } finally {
      state.aiBusy = false;
      el("ai-send-btn").disabled = false;
      el("ai-subtitle").textContent = "AI ya Jamii • Uliza chochote au tuma picha";
      renderAiMessages();
    }
  }

  // --- EVENT WIRING ---
  el("google-signin-btn").addEventListener("click", async () => {
    const errBox = el("auth-error");
    errBox.classList.add("hidden");
    const provider = new GoogleAuthProvider();
    try {
      await signInWithPopup(auth, provider);
    } catch (err) {
      if (err?.code === "auth/popup-blocked") {
        try {
          await signInWithRedirect(auth, provider);
          return;
        } catch (rErr) {
          errBox.textContent = rErr.message || "Imeshindikana kuingia kwa Google.";
          errBox.classList.remove("hidden");
        }
      } else {
        errBox.textContent = err?.message || "Imeshindikana kuingia kwa Google.";
        errBox.classList.remove("hidden");
      }
    }
  });

  el("signout-btn").addEventListener("click", async () => {
    clearAllListeners();
    await signOut(auth);
  });

  document.querySelectorAll(".nav-item").forEach((btn) => {
    btn.addEventListener("click", () => switchTab(btn.dataset.tab));
  });

  el("top-denis-ai-btn").addEventListener("click", () => switchTab("denis-ai"));
  el("locked-banner").addEventListener("click", () => switchTab("payment"));

  document.querySelectorAll(".copy-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      navigator.clipboard?.writeText(btn.dataset.copy || "");
      showToast(`Imenakiliwa: ${btn.dataset.copy}`);
    });
  });

  el("copy-ctrl-btn").addEventListener("click", () => {
    const val = el("copy-ctrl-btn").dataset.copy || "";
    navigator.clipboard?.writeText(val);
    showToast(`Control Number imenakiliwa: ${val}`);
  });

  el("submit-payment-btn").addEventListener("click", async () => {
    const phone = el("pay-phone").value.trim();
    const ref = el("pay-ref").value.trim().toUpperCase();
    const channel = el("pay-channel").value;
    if (phone.length < 6 || phone.length > 20) {
      showToast("Weka namba sahihi ya simu (tarakimu 6–20).");
      return;
    }
    if (ref.length < 4 || ref.length > 64) {
      showToast("Weka namba ya muamala (angalau herufi 4).");
      return;
    }
    const target = channel === "airtel_lipa"
      ? CONSTANTS.AIRTEL_LIPA
      : channel === "tigo_lipa"
        ? CONSTANTS.TIGO_LIPA
        : (state.membership?.controlNumber || generateControlNumber(state.user.uid));

    const btn = el("submit-payment-btn");
    btn.disabled = true;
    try {
      const uid = state.user.uid;
      const reqId = randomId("pay_", 16);
      const batch = writeBatch(db);
      batch.set(doc(db, "payment_requests", reqId), {
        userId: uid,
        userName: (state.user.displayName || "Mwanachama").trim().slice(0, 60) || "Mwanachama",
        userEmail: (state.user.email || "").trim().slice(0, 120),
        phoneNumber: phone,
        channel,
        lipaOrControlTarget: target,
        merchantName: CONSTANTS.MERCHANT_NAME,
        transactionRef: ref,
        amountTzs: CONSTANTS.CONTRIBUTION_TZS,
        status: "pending",
        reviewerNote: "",
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      });
      batch.update(doc(db, "memberships", uid), {
        displayName: (state.user.displayName || "Mwanachama").trim().slice(0, 60) || "Mwanachama",
        status: "pending",
        amountTzs: CONSTANTS.CONTRIBUTION_TZS,
        paymentChannel: channel,
        lastReference: ref,
        updatedAt: serverTimestamp()
      });
      await batch.commit();
      el("pay-ref").value = "";
      showToast("Ombi la TZS 500 limetumwa!");
    } catch (err) {
      showToast(err.message || "Imeshindikana kutuma taarifa.");
    } finally {
      btn.disabled = false;
    }
  });

  el("redeem-code-btn").addEventListener("click", async () => {
    const code = el("join-code-input").value.trim().toUpperCase();
    const expected = (state.membership?.joinCode || "").toUpperCase();
    if (!expected || code !== expected) {
      showToast("Join Code uliyoingiza si sahihi.");
      return;
    }
    try {
      await updateDoc(doc(db, "memberships", state.user.uid), {
        status: "active",
        updatedAt: serverTimestamp()
      });
      showToast("Karibu! Mijadala imefunguliwa.");
      switchTab("topics");
    } catch (err) {
      showToast(err.message || "Imeshindikana kufungua.");
    }
  });

  // Create Topic Modal
  const catSel = el("new-topic-cat");
  CATEGORIES.slice(1).forEach((c) => {
    const opt = document.createElement("option");
    opt.value = c;
    opt.textContent = c;
    catSel.appendChild(opt);
  });

  el("create-topic-fab").addEventListener("click", () => {
    el("new-topic-error").classList.add("hidden");
    el("create-topic-modal").classList.remove("hidden");
  });
  el("cancel-topic-btn").addEventListener("click", () => el("create-topic-modal").classList.add("hidden"));
  el("submit-topic-btn").addEventListener("click", async () => {
    const title = el("new-topic-title").value.trim();
    const desc = el("new-topic-desc").value.trim();
    const cat = el("new-topic-cat").value;
    const errNode = el("new-topic-error");
    if (title.length < 3 || title.length > 100) {
      errNode.textContent = "Kichwa kiwe na herufi 3 hadi 100.";
      errNode.classList.remove("hidden");
      return;
    }
    if (desc.length < 5 || desc.length > 400) {
      errNode.textContent = "Maelezo yawe na herufi 5 hadi 400.";
      errNode.classList.remove("hidden");
      return;
    }
    try {
      await setDoc(doc(collection(db, "topics")), {
        title,
        description: desc,
        category: cat,
        creatorId: state.user.uid,
        creatorName: (state.user.displayName || "Mwanachama").trim().slice(0, 60) || "Mwanachama",
        visibility: "active",
        messageCount: 0,
        lastMessagePreview: "",
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      });
      el("new-topic-title").value = "";
      el("new-topic-desc").value = "";
      el("create-topic-modal").classList.add("hidden");
      showToast("Mada mpya imeanzishwa!");
    } catch (err) {
      errNode.textContent = err.message || "Imeshindikana kuanzisha mada.";
      errNode.classList.remove("hidden");
    }
  });

  // Topic Chat Overlay Events
  el("chat-back-btn").addEventListener("click", () => {
    el("topic-chat-overlay").classList.add("hidden");
    if (state.topicMsgUnsub) {
      try { state.topicMsgUnsub(); } catch {}
      state.topicMsgUnsub = null;
    }
    state.activeTopic = null;
  });

  el("topic-ask-denis-btn").addEventListener("click", () => {
    const t = state.activeTopic;
    el("topic-chat-overlay").classList.add("hidden");
    switchTab("denis-ai");
    if (t) {
      sendAiMessage(`Nisaidie mawazo kuhusu mada hii ya "${t.title}": ${t.description}`);
    }
  });

  el("chat-cancel-reply-btn").addEventListener("click", () => {
    state.replyTarget = null;
    el("chat-reply-banner").classList.add("hidden");
  });

  el("chat-cancel-media-btn").addEventListener("click", () => {
    state.pendingMedia = null;
    el("chat-media-banner").classList.add("hidden");
  });

  el("chat-photo-input").addEventListener("change", async (e) => {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;
    try {
      showToast("Inaandaa picha...");
      const comp = await compressImageFile(file);
      state.pendingMedia = { mediaType: "image", ...comp };
      el("chat-media-label").textContent = "Picha ipo tayari kutumwa";
      el("chat-media-banner").classList.remove("hidden");
    } catch (err) {
      showToast(err.message || "Imeshindikana kusoma picha.");
    }
  });

  el("chat-video-input").addEventListener("change", async (e) => {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;
    try {
      showToast("Inaandaa video...");
      const vid = await prepareVideoFile(file);
      state.pendingMedia = { mediaType: "video", ...vid };
      el("chat-media-label").textContent = "Video ipo tayari kutumwa";
      el("chat-media-banner").classList.remove("hidden");
    } catch (err) {
      showToast(err.message || "Imeshindikana kusoma video.");
    }
  });

  el("chat-send-btn").addEventListener("click", sendTopicMessage);
  el("media-viewer-close").addEventListener("click", () => {
    el("media-viewer-modal").classList.add("hidden");
    el("media-viewer-body").textContent = "";
  });

  // Denis Chatbot Events
  el("ai-send-btn").addEventListener("click", () => sendAiMessage());
  el("ai-reset-btn").addEventListener("click", () => {
    if (state.aiBusy) return;
    state.aiHistory = [];
    state.aiMessages = [];
    el("ai-error-box").classList.add("hidden");
    renderAiMessages();
  });
  el("ai-remove-image-btn").addEventListener("click", () => {
    state.aiPendingImage = null;
    el("ai-image-preview-bar").classList.add("hidden");
  });
  el("ai-image-input").addEventListener("change", async (e) => {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;
    try {
      const comp = await compressImageFile(file, 1024, 900000);
      state.aiPendingImage = {
        base64Main: comp.base64Main,
        dataUrl: `data:image/jpeg;base64,${comp.base64Main}`
      };
      el("ai-image-name").textContent = `Picha: ${file.name}`;
      el("ai-image-preview-bar").classList.remove("hidden");
    } catch (err) {
      showToast(err.message || "Imeshindikana kusoma picha.");
    }
  });

  // Handle redirect sign-in result if popup fell back to redirect
  getRedirectResult(auth).catch(() => undefined);

  onAuthStateChanged(auth, async (user) => {
    clearAllListeners();
    state.user = user;
    if (!user) {
      el("app-shell").classList.add("hidden");
      el("topic-chat-overlay").classList.add("hidden");
      el("auth-view").classList.remove("hidden");
      return;
    }

    state.isAdmin = Boolean(
      user.emailVerified &&
      (user.email || "").toLowerCase() === CONSTANTS.ADMIN_EMAIL.toLowerCase()
    );

    el("auth-view").classList.add("hidden");
    el("app-shell").classList.remove("hidden");
    renderCategoryChips();
    renderHeader();
    renderAiMessages();

    try {
      await ensureMembershipInitialized();
      startListeners();
    } catch (err) {
      showToast(err.message || "Imeshindikana kupakia akaunti.");
    }
  });
}
