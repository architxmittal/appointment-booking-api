const welcome = document.querySelector('#welcome');
const authPage = document.querySelector('#auth');
const dashboard = document.querySelector('#dashboard');
const authError = document.querySelector('#auth-error');
const emailInput = document.querySelector('#email');
const passwordInput = document.querySelector('#password');
const authSubmit = document.querySelector('#auth-submit');
const authMode = document.querySelector('#auth-mode');
const signoutButton = document.querySelector('#signout');

let selectedRole = null;
let createAccount = true;
let signedInAccount = null;
let publicEvents = [];
let audienceReservations = [];

function cookieValue(name) {
  const item = document.cookie.split('; ').find(value => value.startsWith(`${name}=`));
  return item ? decodeURIComponent(item.slice(name.length + 1)) : null;
}

async function api(path, options = {}) {
  const method = (options.method || 'GET').toUpperCase();
  const headers = new Headers(options.headers || {});
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method)) {
    let token = cookieValue('XSRF-TOKEN');
    if (!token) {
      await fetch('/api/auth/csrf', { credentials: 'same-origin' });
      token = cookieValue('XSRF-TOKEN');
    }
    if (token) headers.set('X-XSRF-TOKEN', token);
  }
  const response = await fetch(path, { ...options, headers, credentials: 'same-origin' });
  const body = response.status === 204 ? null : await response.json().catch(() => null);
  if (!response.ok) throw new Error(body?.detail || `Request failed (${response.status})`);
  return body;
}

function escapeHtml(value) {
  const node = document.createElement('span');
  node.textContent = value ?? '';
  return node.innerHTML;
}

function dateRange(start, end) {
  const date = new Intl.DateTimeFormat(undefined, { weekday: 'short', month: 'short', day: 'numeric' }).format(new Date(start));
  const times = new Intl.DateTimeFormat(undefined, { hour: 'numeric', minute: '2-digit' });
  return `${date} · ${times.format(new Date(start))}–${times.format(new Date(end))}`;
}

function setView(view) {
  welcome.classList.toggle('hidden', view !== 'welcome');
  authPage.classList.toggle('hidden', view !== 'auth');
  dashboard.classList.toggle('hidden', view !== 'dashboard');
  signoutButton.classList.toggle('hidden', view !== 'dashboard');
  window.scrollTo({ top: 0, behavior: 'smooth' });
}

function setAuthMode(isCreating) {
  createAccount = isCreating;
  authPage.querySelector('#auth-title').textContent = isCreating
    ? `Create your ${selectedRole === 'HOST' ? 'host' : 'audience'} account.`
    : 'Welcome back.';
  authPage.querySelector('#auth-copy').textContent = isCreating
    ? 'A few details, then you’re in.'
    : 'Sign in with the email linked to this role.';
  authSubmit.innerHTML = `${isCreating ? 'Create account' : 'Sign in'} <span>↗</span>`;
  authMode.textContent = isCreating ? 'Already have an account? Sign in' : 'New here? Create an account';
  authError.textContent = '';
}

async function chooseRole(role) {
  selectedRole = role;
  try {
    const account = await api('/api/auth/me');
    if (account.role === role) {
      await openDashboard(account);
      return;
    }
    await api('/api/auth/logout', { method: 'POST' });
  } catch { /* A signed-out visitor continues to the account form. */ }
  authPage.querySelector('#auth-kicker').innerHTML = `${role === 'HOST' ? 'HOST STUDIO' : 'JOIN THE ROOM'} <span></span>`;
  setAuthMode(true);
  setView('auth');
}

document.querySelectorAll('[data-role]').forEach(button => {
  button.addEventListener('click', () => chooseRole(button.dataset.role));
});

document.querySelector('#back-role').addEventListener('click', () => setView('welcome'));
authMode.addEventListener('click', () => setAuthMode(!createAccount));

authSubmit.addEventListener('click', async () => {
  const email = emailInput.value.trim();
  const password = passwordInput.value;
  authError.textContent = '';
  if (!emailInput.checkValidity()) {
    authError.textContent = 'Enter a valid email address.';
    emailInput.focus();
    return;
  }
  if (createAccount && (password.length < 12 || password.length > 72)) {
    authError.textContent = 'Choose a password between 12 and 72 characters.';
    passwordInput.focus();
    return;
  }
  if (!password) {
    authError.textContent = 'Enter your password.';
    passwordInput.focus();
    return;
  }

  authSubmit.disabled = true;
  try {
    if (createAccount) {
      await api('/api/auth/signup', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ email, password, role: selectedRole })
      });
    }
    const account = await api('/api/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ email, password })
    });
    if (account.role !== selectedRole) {
      await api('/api/auth/logout', { method: 'POST' });
      throw new Error(`That email is registered as ${account.role.toLowerCase()}. Choose that role on the home screen.`);
    }
    await openDashboard(account);
  } catch (error) {
    authError.textContent = error.message;
  } finally {
    authSubmit.disabled = false;
  }
});

async function openDashboard(account) {
  signedInAccount = account;
  document.querySelector('#account-email').textContent = account.email;
  const hostMode = account.role === 'HOST';
  document.querySelector('#host-view').classList.toggle('hidden', !hostMode);
  document.querySelector('#audience-view').classList.toggle('hidden', hostMode);
  document.querySelector('#dashboard-title').textContent = hostMode ? 'Host studio' : 'Your events';
  document.querySelector('#dashboard-kicker').textContent = hostMode ? 'MAKE IT HAPPEN' : 'FIND YOUR PEOPLE';
  setView('dashboard');
  if (hostMode) await loadHostEvents();
  else await loadAudienceEvents();
}

signoutButton.addEventListener('click', async () => {
  try { await api('/api/auth/logout', { method: 'POST' }); }
  finally {
    signedInAccount = null;
    selectedRole = null;
    setView('welcome');
  }
});

async function loadHostEvents() {
  const events = await api('/api/host/events');
  const container = document.querySelector('#host-events');
  if (!events.length) {
    container.innerHTML = '<div class="empty-state">Your first event starts here. Add the details above and publish it.</div>';
    return;
  }
  container.innerHTML = events.map(event => `<article class="event-row"><div><h4>${escapeHtml(event.title)} <span class="status-tag ${event.status.toLowerCase()}">${escapeHtml(event.status)}</span></h4><div class="event-meta">${escapeHtml(dateRange(event.startsAt,event.endsAt))}<br>${escapeHtml(event.venue)} · ${event.reserved}/${event.capacity} places reserved</div></div><div class="row-actions"><button class="small-button" data-attendees="${event.id}">Reservations</button>${event.status === 'PUBLISHED' ? `<button class="small-button" data-edit-event="${event.id}">Edit</button><button class="small-button danger" data-cancel-event="${event.id}">Cancel event</button>` : ''}</div></article>`).join('');
}

document.querySelector('#event-form').addEventListener('submit', async event => {
  event.preventDefault();
  const id = document.querySelector('#event-id').value;
  const details = {
    title: document.querySelector('#event-title').value.trim(),
    description: document.querySelector('#event-description').value.trim(),
    venue: document.querySelector('#event-venue').value.trim(),
    startsAt: new Date(document.querySelector('#event-start').value).toISOString(),
    endsAt: new Date(document.querySelector('#event-end').value).toISOString(),
    capacity: Number(document.querySelector('#event-capacity').value)
  };
  const message = document.querySelector('#host-message');
  try {
    await api(id ? `/api/host/events/${id}` : '/api/host/events', {
      method: id ? 'PUT' : 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(details)
    });
    message.textContent = id ? 'Event updated.' : 'Event published.';
    resetEventForm();
    await loadHostEvents();
  } catch (error) {
    message.textContent = error.message;
  }
});

function localInputValue(value) {
  const date = new Date(value);
  const local = new Date(date.getTime() - date.getTimezoneOffset() * 60000);
  return local.toISOString().slice(0, 16);
}

function resetEventForm() {
  document.querySelector('#event-form').reset();
  document.querySelector('#event-id').value = '';
  document.querySelector('#event-capacity').value = 30;
  document.querySelector('#event-form-title').textContent = 'Create an event';
  document.querySelector('#event-submit-label').textContent = 'Publish event';
  document.querySelector('#event-reset').classList.add('hidden');
}

document.querySelector('#event-reset').addEventListener('click', resetEventForm);

document.querySelector('#host-events').addEventListener('click', async event => {
  const editId = event.target.dataset.editEvent;
  const cancelId = event.target.dataset.cancelEvent;
  const attendeesId = event.target.dataset.attendees;
  try {
    if (editId) {
      const events = await api('/api/host/events');
      const item = events.find(value => value.id === editId);
      if (!item) return;
      document.querySelector('#event-id').value = item.id;
      document.querySelector('#event-title').value = item.title;
      document.querySelector('#event-description').value = item.description;
      document.querySelector('#event-venue').value = item.venue;
      document.querySelector('#event-start').value = localInputValue(item.startsAt);
      document.querySelector('#event-end').value = localInputValue(item.endsAt);
      document.querySelector('#event-capacity').value = item.capacity;
      document.querySelector('#event-form-title').textContent = 'Edit event';
      document.querySelector('#event-submit-label').textContent = 'Save changes';
      document.querySelector('#event-reset').classList.remove('hidden');
      document.querySelector('#event-form').scrollIntoView({ behavior: 'smooth' });
    } else if (cancelId) {
      if (!confirm('Cancel this event? Audience reservations will remain in its history.')) return;
      await api(`/api/host/events/${cancelId}`, { method: 'DELETE' });
      await loadHostEvents();
    } else if (attendeesId) {
      const attendees = await api(`/api/host/events/${attendeesId}/reservations`);
      document.querySelector('#host-reservations-title').textContent = `Reservations · ${attendees.length}`;
      document.querySelector('#host-reservation-list').innerHTML = attendees.length
        ? attendees.map(item => `<div class="reservation-row"><div><h4>${escapeHtml(item.attendeeEmail)}</h4><div class="event-meta">${escapeHtml(item.status)}${item.seatNumber ? ` · seat ${escapeHtml(seatLabel(item.seatNumber))}` : ''} · reserved ${new Date(item.createdAt).toLocaleString()}</div></div></div>`).join('')
        : '<div class="empty-state">No reservations for this event yet.</div>';
      const panel = document.querySelector('#host-reservations');
      panel.classList.remove('hidden');
      panel.scrollIntoView({ behavior: 'smooth' });
    }
  } catch (error) {
    window.alert(error.message);
  }
});

document.querySelector('#close-reservations').addEventListener('click', () => {
  document.querySelector('#host-reservations').classList.add('hidden');
});

async function loadAudienceEvents() {
  publicEvents = await api('/api/events');
  await loadAudienceReservations();
  renderAudienceEvents();
}

function renderAudienceEvents() {
  const container = document.querySelector('#public-events');
  container.innerHTML = publicEvents.length ? publicEvents.map(event => {
    const remaining = event.remaining;
    const mine = audienceReservations.find(item => item.eventId === event.id && item.status === 'CONFIRMED');
    const action = mine ? `Your seat: ${seatLabel(mine.seatNumber)}` : remaining < 1 ? 'Fully reserved' : 'Choose a seat';
    return `<article class="event-card"><div class="event-date">${escapeHtml(dateRange(event.startsAt,event.endsAt))}</div><h3>${escapeHtml(event.title)}</h3><div class="event-host">HOSTED BY ${escapeHtml(event.hostEmail)}</div><p>${escapeHtml(event.description || 'Come along and be part of it.')}</p><div class="event-meta">${escapeHtml(event.venue)}<br>${remaining} ${remaining === 1 ? 'place' : 'places'} left</div><button class="primary-button" data-open-seat-map="${event.id}" ${mine || remaining < 1 ? 'disabled' : ''}>${escapeHtml(action)} <span>↗</span></button><div class="seat-map hidden" id="seat-map-${event.id}"></div></article>`;
  }).join('') : '<div class="empty-state">No upcoming events have been published yet. Check back soon.</div>';
}

function seatLabel(number) {
  let row = Math.floor((number - 1) / 10) + 1;
  let letters = '';
  while (row > 0) {
    row--;
    letters = String.fromCharCode(65 + (row % 26)) + letters;
    row = Math.floor(row / 26);
  }
  return `${letters}${((number - 1) % 10) + 1}`;
}

function drawSeatMap(eventId, seats) {
  const map = document.querySelector(`#seat-map-${CSS.escape(eventId)}`);
  if (!map) return;
  const rows = [];
  for (let i = 0; i < seats.length; i += 10) {
    rows.push(`<div class="seat-row">${seats.slice(i, i + 10).map(seat => `<button type="button" class="seat ${seat.occupied ? 'occupied' : 'available'}" ${seat.occupied ? 'disabled aria-label="Seat occupied"' : `data-reserve-event="${eventId}" data-seat-number="${seat.seatNumber}" aria-label="Choose seat ${seatLabel(seat.seatNumber)}"`}>${seatLabel(seat.seatNumber)}</button>`).join('')}</div>`);
  }
  map.innerHTML = `<div class="seat-map-heading"><strong>Choose your seat</strong><span><i class="seat-key available"></i>Available <i class="seat-key occupied"></i>Occupied</span></div><div class="stage-label">STAGE / FRONT</div><div class="seat-grid">${rows.join('')}</div><p class="seat-map-note">Occupied seats refresh while this map is open.</p>`;
}

async function loadAudienceReservations() {
  audienceReservations = await api('/api/audience/reservations');
  document.querySelector('#my-reservations').innerHTML = audienceReservations.length
    ? audienceReservations.map(item => `<div class="reservation-row"><div><h4>${escapeHtml(item.eventTitle)}</h4><div class="event-meta">${escapeHtml(dateRange(item.startsAt,item.endsAt))}<br>${escapeHtml(item.venue)} · ${escapeHtml(item.status)}${item.seatNumber ? ` · Seat ${escapeHtml(seatLabel(item.seatNumber))}` : ''}</div></div>${item.status === 'CONFIRMED' ? `<button class="small-button danger" data-cancel-reservation="${item.id}">Cancel reservation</button>` : ''}</div>`).join('')
    : '<div class="empty-state">You haven’t reserved a place yet.</div>';
}

document.querySelector('#public-events').addEventListener('click', async event => {
  const openId = event.target.dataset.openSeatMap;
  if (openId) {
    const map = document.querySelector(`#seat-map-${CSS.escape(openId)}`);
    map.classList.toggle('hidden');
    if (!map.classList.contains('hidden')) {
      try { drawSeatMap(openId, await api(`/api/events/${openId}/seats`)); }
      catch (error) { map.innerHTML = `<p class="form-message">${escapeHtml(error.message)}</p>`; }
    }
    return;
  }
  const eventId = event.target.dataset.reserveEvent;
  const seatNumber = Number(event.target.dataset.seatNumber);
  if (!eventId || !seatNumber) return;
  const button = event.target;
  button.disabled = true;
  try {
    await api(`/api/audience/events/${eventId}/reservations?seatNumber=${seatNumber}`, { method: 'POST' });
    await loadAudienceEvents();
  } catch (error) {
    window.alert(error.message);
    await loadAudienceEvents();
  }
});

setInterval(async () => {
  if (!signedInAccount || signedInAccount.role !== 'AUDIENCE') return;
  const openMaps = [...document.querySelectorAll('.seat-map:not(.hidden)')];
  for (const map of openMaps) {
    const eventId = map.id.replace('seat-map-', '');
    try { drawSeatMap(eventId, await api(`/api/events/${eventId}/seats`)); } catch { /* Leave the current map visible if refresh fails. */ }
  }
}, 5000);

document.querySelector('#my-reservations').addEventListener('click', async event => {
  const reservationId = event.target.dataset.cancelReservation;
  if (!reservationId) return;
  if (!confirm('Cancel this reservation?')) return;
  try {
    await api(`/api/audience/reservations/${reservationId}`, { method: 'DELETE' });
    await loadAudienceEvents();
  } catch (error) {
    window.alert(error.message);
  }
});
