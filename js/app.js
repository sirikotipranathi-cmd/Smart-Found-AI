// ===== SmartFind AI - shared application logic =====

const PAGE = document.body.dataset.page;
const API = '/api';

const LS = {
    get(key, fallback) {
        try {
            return JSON.parse(localStorage.getItem(key)) ?? fallback;
        } catch {
            return fallback;
        }
    },
    set(key, value) {
        localStorage.setItem(key, JSON.stringify(value));
    }
};

const $ = selector => document.querySelector(selector);
const esc = value => String(value ?? '').replace(/[&<>"']/g, character => ({
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    '"': '&quot;',
    "'": '&#39;'
}[character]));
const getUser = () => LS.get('sf_user', null);
const getToken = () => LS.get('sf_token', '');

async function api(path, options = {}) {
    const headers = new Headers(options.headers || {});
    if (getToken()) headers.set('Authorization', `Bearer ${getToken()}`);
    if (options.body instanceof URLSearchParams) {
        headers.set('Content-Type', 'application/x-www-form-urlencoded;charset=UTF-8');
    }

    let response;
    try {
        response = await fetch(`${API}${path}`, {
            ...options,
            headers
        });
    } catch (error) {
        throw new Error('Cannot reach SmartFind. Make sure the backend is running.');
    }

    let result;
    try {
        result = await response.json();
    } catch {
        throw new Error('The server returned an invalid response.');
    }
    if (!response.ok) {
        if (response.status === 401 && getToken()) {
            LS.set('sf_user', null);
            LS.set('sf_token', '');
        }
        throw new Error(result.message || 'The request could not be completed.');
    }
    return result;
}

const loadItems = async mine => {
    const items = await api(`/items${mine ? '?mine=true' : ''}`);
    if (!Array.isArray(items)) {
        throw new Error('The server returned an invalid report list.');
    }
    return items.map(item => ({
        ...item,
        type: String(item.type || '').toLowerCase(),
        status: String(item.status || 'Open').toLowerCase() === 'resolved'
            ? 'Resolved' : 'Open'
    }));
};

if (!getUser() && !['home', 'auth'].includes(PAGE)) {
    location.href = 'auth.html';
}

const NAV = [
    ['index.html', 'Home', 'home'],
    ['dashboard.html', 'Dashboard', 'dashboard'],
    ['report-lost.html', 'Report Lost', 'lost'],
    ['report-found.html', 'Report Found', 'found'],
    ['matches.html', 'AI Matches', 'matches'],
    ['notifications.html', 'Notifications', 'notifications'],
    ['my-reports.html', 'My Reports', 'reports']
];

function renderLayout() {
    const user = getUser();
    $('#navbar').innerHTML = `
        <nav class="nav">
            <div class="container">
                <a class="logo" href="index.html">
                    <i class="fa-solid fa-magnifying-glass-location"></i>
                    SmartFind AI
                </a>
                <button class="menu-btn" id="menuBtn" aria-label="Toggle navigation">
                    <i class="fa-solid fa-bars"></i>
                </button>
                <div class="nav-links" id="navLinks">
                    ${NAV.filter(item => user || item[2] === 'home').map(item => `
                        <a href="${item[0]}" class="${PAGE === item[2] ? 'active' : ''}">
                            ${item[1]}${item[2] === 'notifications'
                                ? '<span id="notificationCount" class="notification-count" hidden></span>'
                                : ''}
                        </a>
                    `).join('')}
                    ${user
                        ? `<a href="#" id="logout" class="btn btn-primary btn-sm">
                             <i class="fa-solid fa-right-from-bracket"></i> Logout
                           </a>`
                        : `<a href="auth.html" class="btn btn-primary btn-sm">Login / Register</a>`
                    }
                </div>
            </div>
        </nav>`;
    $('#footer').innerHTML =
        '<footer>&copy; 2026 SmartFind AI - Team TECHTRACE | Intelligent Campus Lost &amp; Found System</footer>';

    $('#menuBtn').onclick = () => $('#navLinks').classList.toggle('open');
    if (user) {
        refreshNotificationBadge();
        $('#logout').onclick = async event => {
            event.preventDefault();
            try {
                await api('/logout', { method: 'POST' });
            } catch (error) {
                console.error('Logout request failed:', error);
            } finally {
                LS.set('sf_user', null);
                LS.set('sf_token', '');
                location.href = 'index.html';
            }
        };
    }
}

async function refreshNotificationBadge() {
    try {
        const [unread, handovers] = await Promise.all([
            api('/notifications?unread=true'),
            api('/handover-requests')
        ]);
        const badge = $('#notificationCount');
        if (!badge) return;
        const count = unread.length + handovers.filter(request =>
            request.incoming && request.status === 'Pending').length;
        badge.textContent = count > 99 ? '99+' : String(count);
        badge.hidden = count === 0;
        badge.setAttribute('aria-label', `${count} unread notifications and requests`);
    } catch (error) {
        console.error('Could not load notification count:', error);
        toast(`Notifications unavailable: ${error.message}`);
    }
}

function toast(message) {
    let element = $('#toast');
    if (!element) {
        element = document.createElement('div');
        element.id = 'toast';
        element.setAttribute('role', 'status');
        document.body.appendChild(element);
    }
    element.textContent = message;
    element.classList.add('show');
    clearTimeout(toast.timer);
    toast.timer = setTimeout(() => element.classList.remove('show'), 3000);
}

function showError(container, error) {
    if (container) {
        container.innerHTML = `<div class="empty">${esc(error.message)}</div>`;
    }
    toast(error.message);
}

function itemCard(item, actions = '') {
    const type = item.type === 'lost' ? 'lost' : 'found';
    const icon = ICONS[item.category] || ICONS.Other;
    return `
        <article class="item-card">
            <div class="thumb ${type}">
                ${item.image
                    ? `<img src="${esc(item.image)}" alt="${esc(item.title)}">`
                    : `<i class="fa-solid ${icon}" aria-hidden="true"></i>`}
                <span class="badge ${type}">${type === 'lost' ? 'Lost' : 'Found'}</span>
            </div>
            <div class="body">
                <h3>${esc(item.title)}</h3>
                <p class="meta"><i class="fa-solid fa-location-dot"></i> ${esc(item.location)}</p>
                <p class="meta"><i class="fa-regular fa-calendar"></i> ${esc(item.date)}</p>
                <p class="desc">${esc(item.desc)}</p>
                <div class="row">
                    <span class="status ${item.status === 'Resolved' ? 'resolved' : 'open'}">
                        ${esc(item.status)}
                    </span>
                    <span>${actions}</span>
                </div>
            </div>
        </article>`;
}

function tokenize(value) {
    const stopWords = new Set([
        'the', 'and', 'for', 'with', 'near', 'from', 'this', 'that',
        'was', 'are', 'has', 'have', 'item', 'found', 'lost'
    ]);
    return new Set(String(value || '').toLowerCase()
        .normalize('NFKD')
        .replace(/\bear[\s-]*pods?\b/g, 'earbud')
        .replace(/\bear[\s-]*buds?\b/g, 'earbud')
        .replace(/[^\p{L}\p{N}]+/gu, ' ')
        .split(/\s+/)
        .filter(word => word.length > 2 && !stopWords.has(word)));
}

function matchScore(lost, found) {
    let score = 0;
    if (lost.category === found.category) score += 20;

    const lostPlace = tokenize(lost.location);
    const foundPlace = tokenize(found.location);
    if (lost.location.toLowerCase() === found.location.toLowerCase()) {
        score += 25;
    } else if ([...lostPlace].some(word => foundPlace.has(word))) {
        score += 12;
    }

    const lostName = tokenize(lost.title);
    const foundName = tokenize(found.title);
    const nameOverlap = [...lostName].filter(word => foundName.has(word)).length;
    const nameUnion = new Set([...lostName, ...foundName]).size;
    if (nameUnion) score += Math.round(30 * nameOverlap / nameUnion);

    const lostDescription = tokenize(lost.desc);
    const foundDescription = tokenize(found.desc);
    const descriptionOverlap = [...lostDescription]
        .filter(word => foundDescription.has(word)).length;
    const descriptionUnion = new Set([
        ...lostDescription, ...foundDescription
    ]).size;
    if (descriptionUnion) {
        score += Math.round(20 * descriptionOverlap / descriptionUnion);
    }

    const lostDate = Date.parse(lost.date);
    const foundDate = Date.parse(found.date);
    if (Number.isFinite(lostDate) && Number.isFinite(foundDate)) {
        const days = Math.abs(lostDate - foundDate) / 86400000;
        score += Math.max(0, 5 - Math.floor(days));
    }
    return Math.min(98, score);
}

function computeMatches(items) {
    const userId = Number(getUser()?.id);
    const lostItems = items.filter(item =>
        item.type === 'lost' && item.status === 'Open');
    const foundItems = items.filter(item =>
        item.type === 'found' && item.status === 'Open');
    return lostItems.flatMap(lost => foundItems
        .filter(found => Number(lost.userId) === userId
            || Number(found.userId) === userId)
        .map(found => ({ lost, found, score: matchScore(lost, found) }))
        .filter(match => match.score >= 25))
        .sort((left, right) => right.score - left.score);
}

function matchCard(match) {
    const userId = Number(getUser()?.id);
    const ownLost = Number(match.lost.userId) === userId;
    const ownFound = Number(match.found.userId) === userId;
    const action = ownLost !== ownFound
        ? `<button class="btn btn-primary btn-sm handover-request"
                   data-lost-item="${esc(match.lost.id)}"
                   data-found-item="${esc(match.found.id)}"
                   style="margin-top:8px">
               ${ownLost ? 'Request campus handover' : 'Offer campus handover'}
           </button>`
        : '<p class="meta">Both reports are yours. Arrange the handover and update their status in My Reports.</p>';
    return `
        <div class="match">
            <div>
                <span class="tag" style="color:var(--red)">${ownLost ? 'YOU LOST' : 'LOST ITEM'}</span>
                <h4>${esc(match.lost.title)}</h4>
                <p class="meta"><i class="fa-solid fa-location-dot"></i> ${esc(match.lost.location)}</p>
                <p class="meta">${esc(match.lost.desc)}</p>
            </div>
            <div class="score">
                <div class="ring" style="--p:${match.score}"><span>${match.score}%</span></div>
                <small class="meta">Match</small>
            </div>
            <div>
                <span class="tag" style="color:var(--green)">${ownFound ? 'YOU FOUND' : 'FOUND ITEM'}</span>
                <h4>${esc(match.found.title)}</h4>
                <p class="meta"><i class="fa-solid fa-location-dot"></i> ${esc(match.found.location)}</p>
                <p class="meta">${esc(match.found.desc)}</p>
                ${action}
            </div>
        </div>`;
}

const pages = {
    async home() {
        const recent = $('#recent');
        try {
            const items = await loadItems(false);
            $('#sLost').textContent = items.filter(item => item.type === 'lost').length;
            $('#sFound').textContent = items.filter(item => item.type === 'found').length;
            $('#sRes').textContent = items.filter(item => item.status === 'Resolved').length;
            recent.innerHTML = items.slice(0, 3).map(item => itemCard(item)).join('')
                || '<div class="empty">No items have been reported yet.</div>';
        } catch (error) {
            showError(recent, error);
        }
    },

    auth() {
        const tabs = document.querySelectorAll('.tabs button');
        const forms = document.querySelectorAll('.auth-box form');
        const show = index => {
            tabs.forEach((tab, i) => tab.classList.toggle('active', i === index));
            forms.forEach((form, i) => form.classList.toggle('active', i === index));
        };
        tabs.forEach((tab, index) => {
            tab.onclick = () => show(index);
        });
        show(0);

        const finishAuth = result => {
            LS.set('sf_user', result.user);
            LS.set('sf_token', result.token);
            toast(`Welcome, ${result.user.name}!`);
            setTimeout(() => location.href = 'dashboard.html', 500);
        };

        $('#loginForm').onsubmit = async event => {
            event.preventDefault();
            const button = event.currentTarget.querySelector('button[type="submit"],button:not([type])');
            button.disabled = true;
            try {
                const result = await api('/login', {
                    method: 'POST',
                    body: new URLSearchParams({
                        email: $('#lEmail').value.trim(),
                        password: $('#lPassword').value
                    })
                });
                finishAuth(result);
            } catch (error) {
                toast(error.message);
            } finally {
                button.disabled = false;
            }
        };

        $('#regForm').onsubmit = async event => {
            event.preventDefault();
            const button = event.currentTarget.querySelector('button[type="submit"],button:not([type])');
            button.disabled = true;
            try {
                const result = await api('/register', {
                    method: 'POST',
                    body: new URLSearchParams({
                        name: $('#rName').value.trim(),
                        rollNumber: $('#rRoll').value.trim(),
                        email: $('#rEmail').value.trim(),
                        password: $('#rPassword').value
                    })
                });
                finishAuth(result);
            } catch (error) {
                toast(error.message);
            } finally {
                button.disabled = false;
            }
        };

        $('#resetForm').onsubmit = async event => {
            event.preventDefault();
            const button = event.currentTarget.querySelector('button');
            button.disabled = true;
            try {
                const result = await api('/reset-password', {
                    method: 'POST',
                    body: new URLSearchParams({
                        email: $('#resetEmail').value.trim(),
                        currentPassword: $('#resetCurrentPassword').value,
                        newPassword: $('#resetNewPassword').value,
                        confirmation: $('#resetConfirmation').value
                    })
                });
                event.currentTarget.reset();
                show(0);
                toast(result.message);
            } catch (error) {
                toast(error.message);
            } finally {
                button.disabled = false;
            }
        };
    },

    async dashboard() {
        try {
            const [items, ownItems] = await Promise.all([
                loadItems(false),
                loadItems(true)
            ]);
            const user = getUser();
            $('#welcome').textContent = `Welcome back, ${user.name}!`;
            const matches = computeMatches(items);
            $('#stats').innerHTML = [
                ['Lost Reports', ownItems.filter(item => item.type === 'lost').length,
                    'fa-circle-exclamation', 'bg-red'],
                ['Found Reports', ownItems.filter(item => item.type === 'found').length,
                    'fa-hand-holding-heart', 'bg-green'],
                ['AI Matches', matches.length, 'fa-wand-magic-sparkles', 'bg-blue'],
                ['Resolved', ownItems.filter(item => item.status === 'Resolved').length,
                    'fa-circle-check', 'bg-amber']
            ].map(stat => `
                <div class="stat">
                    <div class="ic ${stat[3]}"><i class="fa-solid ${stat[2]}"></i></div>
                    <div><h2>${stat[1]}</h2><p>${stat[0]}</p></div>
                </div>`).join('');
            $('#recent').innerHTML = ownItems.slice(0, 3)
                .map(item => itemCard(item)).join('')
                || '<div class="empty">No reports yet.</div>';
            $('#topMatches').innerHTML = matches.slice(0, 2).map(matchCard).join('')
                || '<div class="empty">No matches yet. Report a lost item to get started.</div>';
            attachSecurityButtons();
        } catch (error) {
            showError($('#recent'), error);
        }
    },

    report(type) {
        const dateField = $('#date');
        dateField.value = new Date().toISOString().slice(0, 10);
        $('#category').innerHTML = CATEGORIES
            .map(category => `<option value="${esc(category)}">${esc(category)}</option>`)
            .join('');
        $('#location').innerHTML = LOCATIONS
            .map(location => `<option value="${esc(location)}">${esc(location)}</option>`)
            .join('');

        let image = '';
        $('#image').onchange = event => {
            const file = event.target.files[0];
            if (!file) {
                image = '';
                $('#preview').style.display = 'none';
                return;
            }
            if (!file.type.startsWith('image/') || file.size > 800 * 1024) {
                event.target.value = '';
                toast('Choose an image smaller than 800 KB.');
                return;
            }
            const reader = new FileReader();
            reader.onload = () => {
                image = reader.result;
                $('#preview').src = image;
                $('#preview').style.display = 'block';
            };
            reader.onerror = () => toast('Could not read the selected image.');
            reader.readAsDataURL(file);
        };

        $('#reportForm').onsubmit = async event => {
            event.preventDefault();
            const button = event.currentTarget.querySelector('button');
            button.disabled = true;
            try {
                const result = await api('/items', {
                    method: 'POST',
                    body: new URLSearchParams({
                        type,
                        title: $('#title').value.trim(),
                        category: $('#category').value,
                        location: $('#location').value,
                        date: dateField.value,
                        description: $('#desc').value.trim(),
                        image
                    })
                });
                toast(result.matchesCreated
                    ? `Report submitted. ${result.matchesCreated} likely match notification(s) created.`
                    : 'Report submitted successfully.');
                setTimeout(() => {
                    location.href = type === 'lost' ? 'matches.html' : 'my-reports.html';
                }, 500);
            } catch (error) {
                toast(error.message);
            } finally {
                button.disabled = false;
            }
        };
    },

    async matches() {
        const list = $('#matchList');
        const scan = $('#scan');
        const draw = async () => {
            scan.style.display = 'block';
            try {
                const items = await loadItems(false);
                const matches = computeMatches(items);
                list.innerHTML = matches.map(matchCard).join('')
                    || '<div class="empty">No likely matches yet. Add clear descriptions and locations to improve matching.</div>';
                attachSecurityButtons();
            } catch (error) {
                showError(list, error);
            } finally {
                scan.style.display = 'none';
            }
        };
        $('#runAI').onclick = draw;
        await draw();
    },

    async reports() {
        let tab = 'all';
        let search = '';
        const list = $('#list');
        const draw = async () => {
            try {
                let items = await loadItems(true);
                items = items.filter(item =>
                    (tab === 'all' || item.type === tab)
                    && [item.title, item.desc, item.location, item.category]
                        .some(value => String(value).toLowerCase().includes(search)));
                list.innerHTML = items.map(item => itemCard(item, `
                    ${item.status === 'Open'
                        ? `<button class="btn btn-ghost btn-sm" data-status-id="${item.id}" data-next-status="Resolved" aria-label="Mark resolved">
                             <i class="fa-solid fa-check"></i>
                           </button>`
                        : `<button class="btn btn-ghost btn-sm" data-status-id="${item.id}" data-next-status="Open" aria-label="Reopen report">
                             <i class="fa-solid fa-rotate-left"></i>
                           </button>`}
                    <button class="btn btn-danger btn-sm" data-delete="${item.id}" aria-label="Delete report">
                        <i class="fa-solid fa-trash"></i>
                    </button>`)).join('')
                    || '<div class="empty" style="grid-column:1/-1">No reports found.</div>';

                list.querySelectorAll('[data-status-id]').forEach(button => {
                    button.onclick = async () => {
                        button.disabled = true;
                        try {
                            await api(`/items/${button.dataset.statusId}`, {
                                method: 'PUT',
                                body: new URLSearchParams({
                                    status: button.dataset.nextStatus
                                })
                            });
                            await draw();
                        } catch (error) {
                            toast(error.message);
                            button.disabled = false;
                        }
                    };
                });
                list.querySelectorAll('[data-delete]').forEach(button => {
                    button.onclick = async () => {
                        if (!confirm('Delete this report?')) return;
                        button.disabled = true;
                        try {
                            await api(`/items/${button.dataset.delete}`, {
                                method: 'DELETE'
                            });
                            await draw();
                        } catch (error) {
                            toast(error.message);
                            button.disabled = false;
                        }
                    };
                });
            } catch (error) {
                showError(list, error);
            }
        };

        document.querySelectorAll('.filters button').forEach(button => {
            button.onclick = () => {
                document.querySelectorAll('.filters button')
                    .forEach(item => item.classList.remove('active'));
                button.classList.add('active');
                tab = button.dataset.tab;
                draw();
            };
        });
        $('#search').oninput = event => {
            search = event.target.value.trim().toLowerCase();
            draw();
        };
        await draw();
    },

    async notifications() {
        const list = $('#notificationList');
        const handoverList = $('#handoverList');
        const draw = async () => {
            try {
                const [notifications, handovers] = await Promise.all([
                    api('/notifications'),
                    api('/handover-requests')
                ]);
                list.innerHTML = notifications.map(notification => `
                    <article class="notification-card ${notification.read ? '' : 'unread'}">
                        <div class="notification-card-head">
                            <h2><i class="fa-solid fa-wand-magic-sparkles"></i> Possible item match</h2>
                            <span class="match-score">${notification.score}% match</span>
                        </div>
                        <p>Your report <strong>${esc(notification.yourItem)}</strong> may match
                            <strong>${esc(notification.matchedType)}: ${esc(notification.matchedItem)}</strong>
                            (${esc(notification.category)}).</p>
                        <p class="meta"><i class="fa-solid fa-location-dot"></i>
                            Suggested handover: ${esc(notification.handoverLocation)}</p>
                        <div class="row">
                            <small class="meta">${esc(notification.createdAt)}</small>
                            ${notification.read ? '<span class="status resolved">Read</span>'
                                : `<button class="btn btn-ghost btn-sm" data-read="${notification.id}">Mark as read</button>`}
                        </div>
                    </article>
                `).join('') || '<div class="empty">No match notifications yet. We will notify you when another account reports a likely match.</div>';

                list.querySelectorAll('[data-read]').forEach(button => {
                    button.onclick = async () => {
                        button.disabled = true;
                        try {
                            await api(`/notifications/${button.dataset.read}`, {
                                method: 'PUT',
                                body: new URLSearchParams({ read: 'true' })
                            });
                            await draw();
                            refreshNotificationBadge();
                        } catch (error) {
                            button.disabled = false;
                            toast(error.message);
                        }
                    };
                });

                handoverList.innerHTML = handovers.map(request => {
                    const requestSummary = request.incoming
                        ? `<strong>${esc(request.requesterName)}</strong> ${request.requestType === 'CLAIM' ? 'is requesting' : 'is offering'} a campus handover for <strong>${esc(request.lostItem)}</strong> and <strong>${esc(request.foundItem)}</strong>.`
                        : `You ${request.requestType === 'CLAIM' ? 'requested' : 'offered'} a campus handover for <strong>${esc(request.lostItem)}</strong> and <strong>${esc(request.foundItem)}</strong> with <strong>${esc(request.recipientName)}</strong>.`;
                    const buttons = request.incoming && request.status === 'Pending'
                        ? `<button class="btn btn-primary btn-sm" data-handover-decision="Accepted" data-handover-id="${request.id}">Accept</button>
                           <button class="btn btn-danger btn-sm" data-handover-decision="Declined" data-handover-id="${request.id}">Decline</button>`
                        : '';
                    return `
                        <article class="notification-card ${request.incoming && request.status === 'Pending' ? 'unread' : ''}">
                            <div class="notification-card-head">
                                <h2><i class="fa-solid fa-handshake"></i> ${request.incoming ? 'Handover request' : 'Your handover request'}</h2>
                                <span class="status ${request.status === 'Accepted' ? 'resolved' : 'open'}">${esc(request.status)}</span>
                            </div>
                            <p>${requestSummary}</p>
                            <p class="meta"><i class="fa-solid fa-location-dot"></i>
                                ${request.status === 'Accepted'
                                    ? `Agreed meeting point: ${esc(request.handoverLocation)}.`
                                    : `If accepted, meet at ${esc(request.handoverLocation)} to complete the handover.`}
                            </p>
                            <div class="row">
                                <small class="meta">${esc(request.createdAt)}</small>
                                <span>${buttons}</span>
                            </div>
                        </article>`;
                }).join('') || '<div class="empty">No handover requests yet. Request or offer one from an AI match.</div>';

                handoverList.querySelectorAll('[data-handover-decision]').forEach(button => {
                    button.onclick = async () => {
                        button.disabled = true;
                        const cardButtons = button.closest('.notification-card')
                            .querySelectorAll('[data-handover-decision]');
                        cardButtons.forEach(action => { action.disabled = true; });
                        try {
                            const decision = button.dataset.handoverDecision;
                            await api(`/handover-requests/${button.dataset.handoverId}`, {
                                method: 'PUT',
                                body: new URLSearchParams({
                                    status: decision
                                })
                            });
                            await draw();
                            refreshNotificationBadge();
                            toast(decision === 'Accepted'
                                ? 'Handover accepted. Both reports are now resolved.'
                                : 'Handover request declined.');
                        } catch (error) {
                            cardButtons.forEach(action => { action.disabled = false; });
                            toast(error.message);
                        }
                    };
                });
            } catch (error) {
                showError(list, error);
                showError(handoverList, error);
            }
        };
        await draw();
    }
};

function attachSecurityButtons() {
    document.querySelectorAll('.handover-request').forEach(button => {
        button.onclick = async () => {
            button.disabled = true;
            try {
                const result = await api('/handover-requests', {
                    method: 'POST',
                    body: new URLSearchParams({
                        lostItemId: button.dataset.lostItem,
                        foundItemId: button.dataset.foundItem
                    })
                });
                button.textContent = 'Request sent';
                button.disabled = true;
                toast(result.message);
                refreshNotificationBadge();
            } catch (error) {
                button.disabled = false;
                toast(error.message);
            }
        };
    });
}

renderLayout();
const initialize = {
    home: pages.home,
    auth: pages.auth,
    dashboard: pages.dashboard,
    lost: () => pages.report('lost'),
    found: () => pages.report('found'),
    matches: pages.matches,
    reports: pages.reports,
    notifications: pages.notifications
}[PAGE];

if (initialize) {
    Promise.resolve(initialize()).catch(error => {
        console.error('Page initialization failed:', error);
        toast(error.message || 'This page could not be loaded.');
    });
}
