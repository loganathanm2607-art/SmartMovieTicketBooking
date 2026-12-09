// Smart Movie Ticket Booking System - Web App Frontend
// Supports BOTH Browser Web Serial API (Chrome/Edge COM port) AND Local Java jSerialComm Bridge.

let authToken = localStorage.getItem("smtb_token") || "";
let currentUser = JSON.parse(localStorage.getItem("smtb_user") || "null");
let requirePin = false;

let moviesCache = [];
let showsCache = [];
let selectedSeats = new Set();
let awaitingRfidScan = false;
let lastConfirmedBookingId = null;
let selectedTicketBookingId = null;

// Web Serial state
let webSerialPort = null;
let webSerialReader = null;
let webSerialKeepReading = false;
let lastUidScanned = "";
let lastUidTimestamp = 0;

// Server serial poll timer
let serverPollTimer = null;
let lastServerEpochSeen = 0;

const $ = (id) => document.getElementById(id);

function showToast(msg) {
  const el = $("toast");
  el.textContent = msg;
  el.classList.remove("hidden");
  setTimeout(() => el.classList.add("hidden"), 3500);
}

function normalizeUid(raw) {
  if (!raw) return "";
  const trimmed = raw.trim().toUpperCase();
  if (/^[0-9A-F]{1,2}([\s:-]+[0-9A-F]{1,2})+$/.test(trimmed)) {
    return trimmed
      .split(/[\s:-]+/)
      .map((p) => (p.length === 1 ? "0" + p : p))
      .join(" ");
  }
  const hex = trimmed.replace(/[^0-9A-F]/g, "");
  return (hex.match(/.{1,2}/g) || [trimmed]).join(" ");
}

async function api(path, options = {}) {
  const headers = Object.assign({ "Content-Type": "application/json" }, options.headers || {});
  if (authToken) headers["X-Auth-Token"] = authToken;
  const res = await fetch(path, Object.assign({}, options, { headers }));
  if (res.status === 401 && !path.includes("/api/login")) {
    doLogout(true);
    throw new Error("Session expired. Please sign in again.");
  }
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.error || "Request failed (" + res.status + ")");
  return data;
}

// =========================================================================
// LOGIN / LOGOUT / NAVIGATION
// =========================================================================
$("loginForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  $("loginError").textContent = "";
  try {
    const res = await api("/api/login", {
      method: "POST",
      body: JSON.stringify({
        username: $("loginUser").value.trim(),
        password: $("loginPass").value,
      }),
    });
    authToken = res.token;
    currentUser = { username: res.username, fullName: res.fullName };
    requirePin = !!res.requirePin;
    localStorage.setItem("smtb_token", authToken);
    localStorage.setItem("smtb_user", JSON.stringify(currentUser));
    enterApp();
  } catch (err) {
    $("loginError").textContent = err.message;
  }
});

function doLogout(silent = false) {
  if (!silent && authToken) {
    api("/api/logout", { method: "POST" }).catch(() => {});
  }
  authToken = "";
  currentUser = null;
  localStorage.removeItem("smtb_token");
  localStorage.removeItem("smtb_user");
  if (serverPollTimer) clearInterval(serverPollTimer);
  $("appShell").classList.add("hidden");
  $("loginView").classList.remove("hidden");
}

$("logoutBtn").addEventListener("click", () => doLogout(false));

document.querySelectorAll(".nav-btn").forEach((btn) => {
  btn.addEventListener("click", () => switchPage(btn.dataset.page));
});

function switchPage(page) {
  document.querySelectorAll(".nav-btn").forEach((b) => b.classList.toggle("active", b.dataset.page === page));
  document.querySelectorAll(".page").forEach((p) => p.classList.add("hidden"));
  $("page-" + page).classList.remove("hidden");

  if (page === "dashboard") loadDashboard();
  if (page === "movies") loadMovies();
  if (page === "booking") loadBookingInit();
  if (page === "rfid") loadRfidPage();
  if (page === "tickets") loadTicketsPage();
  if (page === "reports") loadReportsPage();
}

function enterApp() {
  $("loginView").classList.add("hidden");
  $("appShell").classList.remove("hidden");
  $("welcomeText").textContent = `Welcome, ${currentUser.fullName} (${currentUser.username})`;
  switchPage("dashboard");
  startServerSerialPolling();
}

// =========================================================================
// DASHBOARD
// =========================================================================
async function loadDashboard() {
  try {
    const d = await api("/api/dashboard");
    $("kpiMovies").textContent = d.totalMovies;
    $("kpiBookings").textContent = d.totalBookings;
    $("kpiSeats").textContent = d.availableSeats;
    $("kpiCards").textContent = d.registeredCards;
    $("recentBookingsBody").innerHTML = d.recentBookings
      .map(
        (b) => `<tr>
          <td><strong>${b.bookingId}</strong></td>
          <td>${b.customerName}</td>
          <td>${b.movieName}</td>
          <td>${b.showTime}</td>
          <td>${b.seatNumbers}</td>
          <td><code>${b.rfidUid || "-"}</code></td>
          <td>${b.status}</td>
          <td>Rs. ${Number(b.totalAmount).toFixed(2)}</td>
          <td>${b.bookingDate}</td>
        </tr>`
      )
      .join("");
  } catch (err) {
    showToast(err.message);
  }
}
$("refreshDashboardBtn").addEventListener("click", loadDashboard);

// =========================================================================
// MOVIE MANAGEMENT
// =========================================================================
async function loadMovies() {
  try {
    const res = await api("/api/movies");
    moviesCache = res.movies;
    $("moviesTableBody").innerHTML = moviesCache
      .map(
        (m) => `<tr>
          <td>${m.movieId}</td>
          <td><img src="${m.posterPath || "images/poster_default.png"}" class="thumb-img" /></td>
          <td><strong>${m.movieName}</strong></td>
          <td>${m.language}</td>
          <td>${m.durationMinutes} min</td>
          <td>${m.showTime}</td>
          <td>Rs. ${Number(m.ticketPrice).toFixed(2)}</td>
          <td class="btn-row">
            <button class="btn btn-outline btn-sm" onclick="editMovie(${m.movieId})">Edit</button>
            <button class="btn btn-danger btn-sm" onclick="deleteMovie(${m.movieId})">Delete</button>
          </td>
        </tr>`
      )
      .join("");
  } catch (err) {
    showToast(err.message);
  }
}

window.editMovie = (id) => {
  const m = moviesCache.find((x) => x.movieId === id);
  if (!m) return;
  $("movieId").value = m.movieId;
  $("movieName").value = m.movieName;
  $("movieLanguage").value = m.language;
  $("movieDuration").value = m.durationMinutes;
  $("movieGenre").value = m.genre;
  $("movieShowTime").value = m.showTime;
  $("moviePrice").value = m.ticketPrice;
  $("moviePoster").value = m.posterPath || "images/poster_default.png";
};

window.deleteMovie = async (id) => {
  if (!confirm("Delete this movie?")) return;
  try {
    const res = await api("/api/movies?id=" + id, { method: "DELETE" });
    showToast(res.message);
    loadMovies();
  } catch (err) {
    showToast(err.message);
  }
};

$("movieForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  const id = $("movieId").value;
  const payload = {
    movieId: id ? Number(id) : undefined,
    movieName: $("movieName").value.trim(),
    language: $("movieLanguage").value.trim(),
    durationMinutes: Number($("movieDuration").value),
    genre: $("movieGenre").value.trim(),
    showTime: $("movieShowTime").value.trim(),
    ticketPrice: Number($("moviePrice").value),
    posterPath: $("moviePoster").value.trim(),
  };
  try {
    const res = await api("/api/movies", { method: id ? "PUT" : "POST", body: JSON.stringify(payload) });
    showToast(res.message);
    clearMovieForm();
    loadMovies();
  } catch (err) {
    showToast(err.message);
  }
});

function clearMovieForm() {
  $("movieId").value = "";
  $("movieForm").reset();
  $("movieGenre").value = "Drama";
  $("moviePoster").value = "images/poster_default.png";
}
$("clearMovieBtn").addEventListener("click", clearMovieForm);
$("refreshMoviesBtn").addEventListener("click", loadMovies);

// =========================================================================
// BOOKING & INTERACTIVE SEAT MAP + RFID CONFIRMATION
// =========================================================================
async function loadBookingInit() {
  try {
    const [movRes, custRes] = await Promise.all([api("/api/movies"), api("/api/customers")]);
    moviesCache = movRes.movies;
    $("bookMovieSelect").innerHTML = moviesCache
      .map((m) => `<option value="${m.movieId}">${m.movieName} (${m.language})</option>`)
      .join("");
    $("bookCustomerSelect").innerHTML =
      `<option value="0">-- Use RFID Card's Linked Customer --</option>` +
      custRes.customers.map((c) => `<option value="${c.customerId}">${c.fullName} (${c.phone})</option>`).join("");
    await onBookMovieChanged();
  } catch (err) {
    showToast(err.message);
  }
}

async function onBookMovieChanged() {
  const movieId = Number($("bookMovieSelect").value);
  const movie = moviesCache.find((m) => m.movieId === movieId);
  $("bookingPoster").src = (movie && movie.posterPath) || "images/poster_default.png";
  if (!movieId) return;
  const res = await api("/api/shows?movieId=" + movieId);
  showsCache = res.shows;
  $("bookShowSelect").innerHTML = showsCache
    .map((s) => `<option value="${s.showId}">${s.showTime} - ${s.screenName}</option>`)
    .join("");
  await loadSeats();
}

async function loadSeats() {
  selectedSeats.clear();
  const showId = Number($("bookShowSelect").value);
  const show = showsCache.find((s) => s.showId === showId);
  $("bookUnitPrice").textContent = show ? `Rs. ${Number(show.ticketPrice).toFixed(2)}` : "Rs. 0.00";
  if (!showId) return;

  const res = await api("/api/seats?showId=" + showId);
  const availableCount = res.seats.filter((s) => s.status === "AVAILABLE").length;
  $("bookAvailableSeats").textContent = `${availableCount} / ${res.seats.length}`;

  $("seatGrid").innerHTML = res.seats
    .map((s) => {
      const booked = s.status !== "AVAILABLE";
      return `<button type="button" class="seat-btn ${booked ? "booked" : ""}" data-seat="${s.seatNumber}" ${
        booked ? "disabled" : ""
      }>${s.seatNumber}</button>`;
    })
    .join("");

  document.querySelectorAll(".seat-btn:not(.booked)").forEach((btn) => {
    btn.addEventListener("click", () => {
      const seat = btn.dataset.seat;
      if (selectedSeats.has(seat)) {
        selectedSeats.delete(seat);
        btn.classList.remove("selected");
      } else {
        selectedSeats.add(seat);
        btn.classList.add("selected");
      }
      updateBookingSummary();
    });
  });
  updateBookingSummary();
}

function updateBookingSummary() {
  const showId = Number($("bookShowSelect").value);
  const show = showsCache.find((s) => s.showId === showId);
  const price = show ? Number(show.ticketPrice) : 0;
  const arr = Array.from(selectedSeats).sort();
  $("bookSelectedSeats").textContent = arr.length ? arr.join(", ") : "None";
  $("bookTotalPrice").textContent = `Rs. ${(arr.length * price).toFixed(2)}`;
}

$("bookMovieSelect").addEventListener("change", onBookMovieChanged);
$("bookShowSelect").addEventListener("change", loadSeats);
$("refreshBookingBtn").addEventListener("click", loadBookingInit);

$("confirmBookingBtn").addEventListener("click", () => {
  if (!selectedSeats.size) {
    showToast("Select at least 1 available seat first.");
    return;
  }
  awaitingRfidScan = true;
  $("confirmBookingBtn").disabled = true;
  $("cancelScanBtn").classList.remove("hidden");
  $("openBookedTicketBtn").classList.add("hidden");

  $("outRfidDetected").textContent = "WAITING FOR RFID CARD SCAN...";
  $("outRfidDetected").style.color = "var(--amber)";
  $("outCardUid").textContent = "Tap card on RC522 reader";
  $("outCustomerName").textContent = "-";
  $("outBookingStatus").textContent = "PENDING_RFID";
  $("outMovieName").textContent = $("bookMovieSelect").selectedOptions[0]?.textContent || "-";
  $("outSeatNumber").textContent = Array.from(selectedSeats).sort().join(", ");
  $("outBookingId").textContent = "Pending...";
});

$("cancelScanBtn").addEventListener("click", () => {
  awaitingRfidScan = false;
  $("confirmBookingBtn").disabled = false;
  $("cancelScanBtn").classList.add("hidden");
  $("outRfidDetected").textContent = "Scan cancelled";
  $("outRfidDetected").style.color = "var(--muted)";
  $("outBookingStatus").textContent = "CANCELLED";
});

$("openBookedTicketBtn").addEventListener("click", () => {
  if (lastConfirmedBookingId) {
    selectedTicketBookingId = lastConfirmedBookingId;
    switchPage("tickets");
  }
});

$("simWhiteBtn").addEventListener("click", () => handleIncomingUid("09 AF 00 07", "Simulated"));
$("simBlueBtn").addEventListener("click", () => handleIncomingUid("A2 30 24 07", "Simulated"));

async function handleIncomingUid(rawUid, sourceLabel) {
  const uid = normalizeUid(rawUid);
  const now = Date.now();
  if (uid === lastUidScanned && now - lastUidTimestamp < 2500) {
    appendSerialLog(`Duplicate scan ignored within 2.5s cooldown: ${uid}`);
    return;
  }
  lastUidScanned = uid;
  lastUidTimestamp = now;

  appendSerialLog(`[${sourceLabel}] Detected UID: ${uid}`);
  if ($("chkAutoFillUid").checked) {
    $("rfidUidInput").value = uid;
  }

  if (!awaitingRfidScan) return;
  awaitingRfidScan = false;
  $("cancelScanBtn").classList.add("hidden");

  let pin = "";
  if (requirePin) {
    pin = prompt(`Enter Card Verification PIN for ${uid} (demo PIN: 1234):`) || "";
  }

  try {
    const res = await api("/api/bookings/confirm", {
      method: "POST",
      body: JSON.stringify({
        movieId: Number($("bookMovieSelect").value),
        showId: Number($("bookShowSelect").value),
        customerId: Number($("bookCustomerSelect").value),
        paymentMethod: $("bookPaymentMethod").value,
        seats: Array.from(selectedSeats).sort(),
        rfidUid: uid,
        pin,
      }),
    });

    lastConfirmedBookingId = res.bookingId;
    $("outRfidDetected").textContent = res.rfidDetected;
    $("outRfidDetected").style.color = "var(--green)";
    $("outCardUid").textContent = `${res.rfidUid} (${sourceLabel})`;
    $("outCustomerName").textContent = res.customerName;
    $("outBookingStatus").textContent = res.bookingStatus;
    $("outMovieName").textContent = res.movieName;
    $("outSeatNumber").textContent = res.seatNumbers;
    $("outBookingId").textContent = res.bookingId;

    $("confirmBookingBtn").disabled = false;
    $("openBookedTicketBtn").classList.remove("hidden");
    showToast(`Booking ${res.bookingId} confirmed via RFID!`);
    await loadSeats();
  } catch (err) {
    $("outRfidDetected").textContent = "INVALID / REJECTED";
    $("outRfidDetected").style.color = "var(--red)";
    $("outCardUid").textContent = uid;
    $("outBookingStatus").textContent = err.message;
    $("confirmBookingBtn").disabled = false;
    showToast("RFID Verification Failed: " + err.message);
  }
}

// =========================================================================
// BROWSER WEB SERIAL API (CONNECT TO AVAILABLE USB COM PORT IN CHROME/EDGE)
// =========================================================================
function appendSerialLog(line) {
  const el = $("serialMonitor");
  el.textContent += `\n${line}`;
  el.scrollTop = el.scrollHeight;
}

function updateSerialBadge(connected, label) {
  const badge = $("serialBadge");
  badge.textContent = connected ? `ESP32: ${label}` : "ESP32: Not Connected";
  badge.className = "status-pill " + (connected ? "connected" : "disconnected");
  $("outPortMode").textContent = connected ? label : "Not Connected (or use Simulate)";
}

async function connectWebSerial() {
  if (!("serial" in navigator)) {
    alert(
      "Your current browser does not support Web Serial API.\n\n" +
        "Use Google Chrome or Microsoft Edge to connect COM ports directly in the browser, OR use Option B (Local Java Server COM Port) below."
    );
    return;
  }
  try {
    webSerialPort = await navigator.serial.requestPort();
    await webSerialPort.open({ baudRate: 115200 });
    webSerialKeepReading = true;
    updateSerialBadge(true, "Browser USB COM Connected");
    appendSerialLog("Browser Web Serial connected @ 115200 baud.");

    const decoder = new TextDecoderStream();
    webSerialPort.readable.pipeTo(decoder.writable).catch(() => {});
    webSerialReader = decoder.readable.getReader();

    let buffer = "";
    while (webSerialKeepReading) {
      const { value, done } = await webSerialReader.read();
      if (done) break;
      if (value) {
        buffer += value;
        const lines = buffer.split(/\r?\n/);
        buffer = lines.pop();
        for (const rawLine of lines) {
          const line = rawLine.trim();
          if (!line) continue;
          appendSerialLog("RX <- " + line);
          const up = line.toUpperCase();
          if (up.startsWith("UID:")) {
            handleIncomingUid(line.substring(4), "Browser USB COM");
          } else if (up.startsWith("CARD UID:")) {
            handleIncomingUid(line.substring(9), "Browser USB COM");
          } else if (/^[0-9A-F]{1,2}([\s:-]+[0-9A-F]{1,2}){3,9}$/i.test(line)) {
            handleIncomingUid(line, "Browser USB COM");
          }
        }
      }
    }
  } catch (err) {
    appendSerialLog("Web Serial closed/error: " + err.message);
    updateSerialBadge(false, "Disconnected");
  }
}

async function disconnectWebSerial() {
  webSerialKeepReading = false;
  try {
    if (webSerialReader) await webSerialReader.cancel();
    if (webSerialPort) await webSerialPort.close();
  } catch (_) {}
  webSerialReader = null;
  webSerialPort = null;
  updateSerialBadge(false, "Disconnected");
  appendSerialLog("Browser Web Serial disconnected.");
}

$("topConnectWebSerialBtn").addEventListener("click", connectWebSerial);
$("webSerialConnectBtn").addEventListener("click", connectWebSerial);
$("webSerialDisconnectBtn").addEventListener("click", disconnectWebSerial);

// =========================================================================
// SERVER-SIDE jSerialComm FALLBACK & RFID CARD CRUD
// =========================================================================
async function refreshServerPorts() {
  try {
    const res = await api("/api/serial/ports");
    const sel = $("serverPortSelect");
    sel.innerHTML = `<option value="AUTO">AUTO - Auto-detect ESP32</option>` +
      res.ports.map((p) => `<option value="${p}">${p}</option>`).join("");
    if (res.connected) updateSerialBadge(true, "Server " + res.activePort);
  } catch (_) {}
}

$("refreshServerPortsBtn").addEventListener("click", refreshServerPorts);
$("connectServerPortBtn").addEventListener("click", async () => {
  try {
    const res = await api("/api/serial/connect", {
      method: "POST",
      body: JSON.stringify({ port: $("serverPortSelect").value }),
    });
    updateSerialBadge(true, "Server " + res.activePort);
    appendSerialLog(res.message);
  } catch (err) {
    showToast(err.message);
  }
});
$("disconnectServerPortBtn").addEventListener("click", async () => {
  await api("/api/serial/disconnect", { method: "POST" });
  updateSerialBadge(false, "Disconnected");
});

function startServerSerialPolling() {
  if (serverPollTimer) clearInterval(serverPollTimer);
  serverPollTimer = setInterval(async () => {
    if (!authToken) return;
    try {
      const st = await api("/api/serial/status");
      if (st.connected && !webSerialPort) {
        updateSerialBadge(true, "Server " + st.activePort);
      }
      if (st.lastScanEpoch && st.lastScanEpoch > lastServerEpochSeen && st.lastUid) {
        lastServerEpochSeen = st.lastScanEpoch;
        handleIncomingUid(st.lastUid, "Server COM");
      }
    } catch (_) {}
  }, 800);
}

async function loadRfidPage() {
  refreshServerPorts();
  try {
    const [cardsRes, custRes] = await Promise.all([api("/api/rfid-cards"), api("/api/customers")]);
    requirePin = !!cardsRes.requirePin;
    $("chkRequirePin").checked = requirePin;

    $("rfidCustomerSelect").innerHTML =
      `<option value="0">-- Unassigned --</option>` +
      custRes.customers.map((c) => `<option value="${c.customerId}">${c.fullName} (${c.phone})</option>`).join("");

    $("rfidCardsBody").innerHTML = cardsRes.cards
      .map(
        (c) => `<tr>
          <td>${c.cardId}</td>
          <td><code>${c.cardUid}</code></td>
          <td>${c.cardLabel}</td>
          <td>${c.customerName || "Unassigned"}</td>
          <td>${c.status}</td>
          <td>${c.lastScannedAt}</td>
          <td class="btn-row">
            <button class="btn btn-outline btn-sm" onclick="fillCardForm('${c.cardUid}', '${c.cardLabel.replace(/'/g, "")}', ${c.customerId || 0}, '${c.status}')">Edit</button>
            <button class="btn btn-danger btn-sm" onclick="deleteRfidCard(${c.cardId})">Delete</button>
          </td>
        </tr>`
      )
      .join("");
  } catch (err) {
    showToast(err.message);
  }
}

window.fillCardForm = (uid, label, custId, status) => {
  $("rfidUidInput").value = uid;
  $("rfidLabelInput").value = label;
  $("rfidCustomerSelect").value = custId || 0;
  $("rfidStatusSelect").value = status;
};

window.deleteRfidCard = async (id) => {
  if (!confirm("Delete this RFID card?")) return;
  await api("/api/rfid-cards?id=" + id, { method: "DELETE" });
  loadRfidPage();
};

$("rfidCardForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const res = await api("/api/rfid-cards", {
      method: "POST",
      body: JSON.stringify({
        cardUid: $("rfidUidInput").value.trim(),
        cardLabel: $("rfidLabelInput").value.trim(),
        customerId: Number($("rfidCustomerSelect").value),
        status: $("rfidStatusSelect").value,
        pin: $("rfidPinInput").value,
      }),
    });
    $("rfidPinInput").value = "";
    showToast(res.message);
    loadRfidPage();
  } catch (err) {
    showToast(err.message);
  }
});

$("chkRequirePin").addEventListener("change", async () => {
  requirePin = $("chkRequirePin").checked;
  await api("/api/rfid-cards", { method: "POST", body: JSON.stringify({ requirePin }) });
  showToast("PIN verification setting saved.");
});

$("customerForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    await api("/api/customers", {
      method: "POST",
      body: JSON.stringify({
        fullName: $("custName").value.trim(),
        phone: $("custPhone").value.trim(),
        email: $("custEmail").value.trim(),
      }),
    });
    $("customerForm").reset();
    showToast("Customer added!");
    loadRfidPage();
  } catch (err) {
    showToast(err.message);
  }
});

// =========================================================================
// DIGITAL TICKETS & REPORTS
// =========================================================================
let ticketsCache = [];

async function loadTicketsPage() {
  const res = await api("/api/bookings");
  ticketsCache = res.bookings;
  $("ticketBookingsBody").innerHTML = ticketsCache
    .map(
      (b) => `<tr style="cursor:pointer" onclick="selectTicket('${b.bookingId}')">
        <td><strong>${b.bookingId}</strong></td>
        <td>${b.customerName}</td>
        <td>${b.movieName}</td>
        <td>${b.seatNumbers}</td>
        <td>${b.bookingStatus}</td>
      </tr>`
    )
    .join("");
  const firstId = selectedTicketBookingId || (ticketsCache[0] && ticketsCache[0].bookingId);
  if (firstId) selectTicket(firstId);
}

window.selectTicket = (bookingId) => {
  selectedTicketBookingId = bookingId;
  const b = ticketsCache.find((x) => x.bookingId === bookingId);
  if (!b) return;
  $("tBookingId").textContent = b.bookingId;
  $("tCustomer").textContent = b.customerName;
  $("tMovie").textContent = b.movieName;
  $("tShowTime").textContent = b.showTime;
  $("tSeats").textContent = b.seatNumbers;
  $("tPrice").textContent = `Rs. ${Number(b.totalAmount).toFixed(2)}`;
  $("tDate").textContent = b.bookingDate;
  $("tRfidStatus").textContent = (b.rfidVerified ? "VERIFIED (" : "NOT VERIFIED (") + b.bookingStatus + ")";
  $("tRfidUid").textContent = b.rfidUid || "N/A";
};

$("refreshTicketsBtn").addEventListener("click", loadTicketsPage);
$("printTicketBtn").addEventListener("click", () => window.print());
$("downloadPdfBtn").addEventListener("click", () => {
  if (!selectedTicketBookingId) return showToast("Select a booking first.");
  window.open(`/api/tickets/pdf?bookingId=${encodeURIComponent(selectedTicketBookingId)}&token=${encodeURIComponent(authToken)}`, "_blank");
});

async function loadReportsPage() {
  const r = await api("/api/reports");
  $("repSales").textContent = `Rs. ${Number(r.totalSales).toFixed(2)}`;
  $("repCount").textContent = r.confirmedBookings;
  $("repSeats").textContent = r.seatsSold;

  $("repDailyBody").innerHTML = r.daily
    .map((d) => `<tr><td>${d.date}</td><td>${d.bookings}</td><td>${d.seats}</td><td>Rs. ${Number(d.revenue).toFixed(2)}</td></tr>`)
    .join("");
  $("repMovieBody").innerHTML = r.movieWise
    .map((m) => `<tr><td>${m.movieName}</td><td>${m.language}</td><td>${m.bookings}</td><td>${m.seats}</td><td>Rs. ${Number(m.revenue).toFixed(2)}</td></tr>`)
    .join("");
  $("repPaymentsBody").innerHTML = r.payments
    .map((p) => `<tr><td>${p.paymentId}</td><td>${p.bookingId}</td><td>${p.customerName}</td><td>${p.method}</td><td>${p.status}</td><td><code>${p.transactionRef}</code></td><td>Rs. ${Number(p.amount).toFixed(2)}</td><td>${p.paymentDate}</td></tr>`)
    .join("");
}
$("refreshReportsBtn").addEventListener("click", loadReportsPage);

// Auto-restore session on page reload
if (authToken && currentUser) {
  enterApp();
}
