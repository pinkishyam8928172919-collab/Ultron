        // ==========================================
        // 1. CONFIGURATION & PERSISTENT STATE
        // ==========================================
        const THEMES = [
            { name: 'Crimson Red',  hex: '#ff1e2e' },
            { name: 'Cyber Cyan',   hex: '#00e5ff' },
            { name: 'Plasma Amber', hex: '#ff9100' },
            { name: 'Neon Purple',  hex: '#a855f7' },
            { name: 'Emerald',      hex: '#10b981' },
            { name: 'Pure White',   hex: '#ffffff' }
        ];

        const PERMISSION_DEFS = [
            { id: 'mic',           label: 'Microphone',                 type: 'toggle' },
            { id: 'camera',        label: 'Camera & Torch',             type: 'toggle' },
            { id: 'notifications', label: 'Notifications',              type: 'toggle' },
            { id: 'all',           label: 'All Permissions',            type: 'grant'  },
            { id: 'wakeword',      label: '"Hey ULTRON" Wake Mode',     type: 'toggle' }
        ];

        const MOBILE_CONTROLS = [
            { id: 'launchApp',     label: 'Apps',       icon: '🚀' },
            { id: 'battery',       label: 'Battery',    icon: '🔋' },
            { id: 'torch',         label: 'Torch',      icon: '🔦' },
            { id: 'camera',        label: 'Camera',     icon: '📷' },
            { id: 'gallery',       label: 'Gallery',    icon: '🖼️' },
            { id: 'wifi',          label: 'Wi-Fi',      icon: '📶' },
            { id: 'bluetooth',     label: 'Bluetooth',  icon: 'ᛒ'  },
            { id: 'notifications', label: 'Alerts',     icon: '🔔' },
            { id: 'pickFile',      label: 'Files',      icon: '📄' },
            { id: 'alarm',         label: 'Alarm',      icon: '⏰' },
            { id: 'share',         label: 'Share',      icon: '📤' },
            { id: 'openUrl',       label: 'Browser',    icon: '🌐' }
        ];

        const ULTRON_FALLBACK_REPLIES = {
            male: [
                'ULTRON online, Boss. All systems ready. What shall we accomplish today?',
                'Systems nominal hain. Koi bhi app open karne ya task ke liye bolo.',
                'Neural core active hai. Aaj kya build ya control karna hai?'
            ],
            female: [
                'Jocasta core active hai. Boliye, main aapki kaise madad karu?',
                'All systems ready hain. Apna agla command dijiye.',
                'Hybrid core online hai. Main sun rahi hu.'
            ]
        };

        const DEFAULT_STATE = {
            geminiKey: '',
            core: 'male',
            voiceRate: 1.0,
            voiceVolume: 100,
            memoryEnabled: true,
            memories: [
                { id: 'm1', text: 'User is building Project ULTRON for Android' },
                { id: 'm2', text: 'Preferred language: Hinglish & English' }
            ],
            notes: [
                { id: 'n1', text: 'Test ULTRON native APK voice & mobile controls' }
            ],
            execLogs: [],
            permissions: {
                mic: true,
                camera: false,
                notifications: false,
                wakeword: false
            },
            torchOn: false,
            lastReply: '',
            themeHex: '#ff1e2e',
            themeName: 'Crimson Red'
        };

        const STORAGE_KEY = 'ultron_hybrid_os_v8';
        const hasNative = () => typeof window.UltronNative !== 'undefined' && window.UltronNative !== null;

        let appState = loadState();
        let micOn = false; // mic toggle: stays on until user turns it off
        let voicePhase = 'idle'; // 'idle' | 'listening' | 'thinking' | 'speaking'
        let voiceTimers = [];
        let activeRecognition = null;
        let captionHideTimer = null;

        function loadState() {
            try {
                const raw = localStorage.getItem(STORAGE_KEY);
                if (!raw) return JSON.parse(JSON.stringify(DEFAULT_STATE));
                const parsed = JSON.parse(raw);
                return {
                    ...JSON.parse(JSON.stringify(DEFAULT_STATE)),
                    ...parsed,
                    permissions: { ...DEFAULT_STATE.permissions, ...(parsed.permissions || {}) }
                };
            } catch {
                return JSON.parse(JSON.stringify(DEFAULT_STATE));
            }
        }

        function saveState() {
            try { localStorage.setItem(STORAGE_KEY, JSON.stringify(appState)); } catch {}
            try { if (hasNative() && typeof window.UltronNative.syncState === 'function') window.UltronNative.syncState(JSON.stringify({ memories: appState.memories, memoryEnabled: appState.memoryEnabled, core: appState.core })); } catch {}
        }

        function hexToRgb(hex) {
            const c = hex.replace('#', '');
            const full = c.length === 3 ? c.split('').map(x => x + x).join('') : c;
            const n = parseInt(full, 16);
            return { r: (n >> 16) & 255, g: (n >> 8) & 255, b: n & 255 };
        }

        function esc(str) {
            return String(str).replace(/[&<>"']/g, m => ({ '&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;' }[m]));
        }

        // ==========================================
        // 2. LIGHTWEIGHT AMBIENT EMBERS CANVAS
        // ==========================================
        const emberCanvas = document.getElementById('ember-canvas');
        const emberCtx = emberCanvas.getContext('2d');
        let embers = [];
        let accentRgb = hexToRgb(appState.themeHex);

        function resizeEmbers() {
            const rect = emberCanvas.parentElement.getBoundingClientRect();
            emberCanvas.width = rect.width;
            emberCanvas.height = rect.height;
        }

        function initEmbers() {
            resizeEmbers();
            embers = Array.from({ length: 28 }, () => ({
                x: Math.random() * emberCanvas.width,
                y: Math.random() * emberCanvas.height,
                r: 0.7 + Math.random() * 1.25,
                vy: 0.14 + Math.random() * 0.32,
                vx: (Math.random() - 0.5) * 0.16,
                alpha: 0.1 + Math.random() * 0.36
            }));
        }

        function animateEmbers() {
            emberCtx.clearRect(0, 0, emberCanvas.width, emberCanvas.height);
            const boost = voicePhase !== 'idle' ? 1.9 : 1;
            for (const p of embers) {
                p.y -= p.vy * boost;
                p.x += p.vx;
                if (p.y < -8) { p.y = emberCanvas.height + 8; p.x = Math.random() * emberCanvas.width; }
                if (p.x < -8) p.x = emberCanvas.width + 8;
                if (p.x > emberCanvas.width + 8) p.x = -8;
                emberCtx.beginPath();
                emberCtx.arc(p.x, p.y, p.r, 0, Math.PI * 2);
                emberCtx.fillStyle = `rgba(${accentRgb.r}, ${accentRgb.g}, ${accentRgb.b}, ${p.alpha})`;
                emberCtx.fill();
            }
            requestAnimationFrame(animateEmbers);
        }
        window.addEventListener('resize', resizeEmbers);

        // ==========================================
        // 3. INLINE MODAL & TOAST
        // ==========================================
        const modalEl = document.getElementById('ultron-modal');
        const modalTitle = document.getElementById('modal-title');
        const modalDesc = document.getElementById('modal-desc');
        const modalInput = document.getElementById('modal-input');
        let modalConfirmFn = null;

        function openModal({ title, desc, withInput = false, placeholder = '', confirmText = 'Confirm', onConfirm }) {
            modalTitle.textContent = title;
            modalDesc.textContent = desc;
            document.getElementById('modal-confirm').textContent = confirmText;
            modalConfirmFn = onConfirm;
            if (withInput) {
                modalInput.classList.remove('hidden');
                modalInput.value = '';
                modalInput.placeholder = placeholder;
                setTimeout(() => modalInput.focus(), 40);
            } else {
                modalInput.classList.add('hidden');
            }
            modalEl.classList.remove('hidden');
        }

        function closeModal() {
            modalEl.classList.add('hidden');
            modalConfirmFn = null;
        }

        document.getElementById('modal-cancel').addEventListener('click', closeModal);
        document.getElementById('modal-confirm').addEventListener('click', () => {
            const val = modalInput.value.trim();
            const fn = modalConfirmFn;
            closeModal();
            if (fn) fn(val);
        });
        modalInput.addEventListener('keydown', e => { if (e.key === 'Enter') document.getElementById('modal-confirm').click(); });

        const toastEl = document.getElementById('toast');
        let toastTimer = null;
        function showToast(msg) {
            toastEl.textContent = msg;
            toastEl.classList.add('show');
            clearTimeout(toastTimer);
            toastTimer = setTimeout(() => toastEl.classList.remove('show'), 1800);
        }

        // ==========================================
        // 4. NETWORK & HYBRID STATUS
        // ==========================================
        function updateNetworkUI(forceOnline = null) {
            let online = navigator.onLine;
            if (forceOnline !== null) online = !!forceOnline;
            else if (hasNative() && typeof window.UltronNative.isOnline === 'function') {
                try { online = !!window.UltronNative.isOnline(); } catch {}
            }

            const dot = document.getElementById('net-dot');
            const hDot = document.getElementById('hybrid-dot');
            const hLabel = document.getElementById('hybrid-label');
            const bPill = document.getElementById('bridge-pill');

            dot.classList.toggle('offline', !online);
            hDot.classList.toggle('offline', !online);
            hLabel.textContent = online ? 'ONLINE GEMINI' : 'OFFLINE LOCAL CONTROL';

            if (hasNative()) {
                bPill.textContent = 'ANDROID NATIVE';
                bPill.classList.add('native');
            } else {
                bPill.textContent = 'WEB PREVIEW';
                bPill.classList.remove('native');
            }
        }
        window.addEventListener('online', () => updateNetworkUI(true));
        window.addEventListener('offline', () => updateNetworkUI(false));

        // ==========================================
        // 5. LIVE THEME COLOUR ENGINE
        // ==========================================
        function applyThemeColor(hex, name = 'Custom', silent = false) {
            appState.themeHex = hex;
            appState.themeName = name;
            accentRgb = hexToRgb(hex);
            const { r, g, b } = accentRgb;
            const root = document.documentElement.style;

            root.setProperty('--accent', hex);
            root.setProperty('--accent-rgb', `${r}, ${g}, ${b}`);
            root.setProperty('--accent-glow', `rgba(${r}, ${g}, ${b}, 0.62)`);
            root.setProperty('--accent-dim', `rgba(${r}, ${g}, ${b}, 0.14)`);
            root.setProperty('--bg-ambient', `rgba(${Math.round(r * 0.2)}, ${Math.round(g * 0.2)}, ${Math.round(b * 0.2)}, 0.88)`);

            document.getElementById('active-color-name').textContent = name;
            document.getElementById('custom-color-picker').value = hex;
            document.getElementById('custom-hex-label').textContent = hex.toUpperCase();

            renderColorSwatches();
            saveState();
            if (!silent) showToast(name.toUpperCase());
        }

        function renderColorSwatches() {
            const container = document.getElementById('color-swatches');
            container.innerHTML = '';
            THEMES.forEach(t => {
                const active = appState.themeHex.toLowerCase() === t.hex.toLowerCase();
                const btn = document.createElement('button');
                btn.className = `swatch-btn${active ? ' active' : ''}`;
                btn.innerHTML = `
                    <span class="swatch-dot" style="background:${t.hex}; box-shadow: 0 0 10px ${t.hex};"></span>
                    <span>${t.name.split(' ')[0]}</span>
                `;
                btn.addEventListener('click', () => applyThemeColor(t.hex, t.name));
                container.appendChild(btn);
            });
        }

        document.getElementById('custom-color-picker').addEventListener('input', e => {
            applyThemeColor(e.target.value, 'Custom', true);
        });

        // ==========================================
        // 6. DRAWERS & LEFT TABS
        // ==========================================
        const backdrop = document.getElementById('drawer-backdrop');
        const leftDrawer = document.getElementById('left-drawer');
        const rightDrawer = document.getElementById('right-drawer');

        function openDrawer(side) {
            backdrop.classList.add('open');
            if (side === 'left') {
                rightDrawer.classList.remove('open');
                leftDrawer.classList.add('open');
            } else {
                leftDrawer.classList.remove('open');
                rightDrawer.classList.add('open');
            }
        }

        function closeDrawers() {
            backdrop.classList.remove('open');
            leftDrawer.classList.remove('open');
            rightDrawer.classList.remove('open');
        }

        document.getElementById('btn-left-menu').addEventListener('click', () => openDrawer('left'));
        document.getElementById('btn-right-settings').addEventListener('click', () => openDrawer('right'));
        document.getElementById('close-left-drawer').addEventListener('click', closeDrawers);
        document.getElementById('close-right-drawer').addEventListener('click', closeDrawers);
        backdrop.addEventListener('click', closeDrawers);

        function setLeftTab(tab) {
            const isCore = tab === 'core';
            document.getElementById('tab-panel-core').classList.toggle('hidden', !isCore);
            document.getElementById('tab-panel-mobile').classList.toggle('hidden', isCore);
            document.getElementById('tab-btn-core').classList.toggle('active', isCore);
            document.getElementById('tab-btn-mobile').classList.toggle('active', !isCore);
        }

        document.getElementById('tab-btn-core').addEventListener('click', () => setLeftTab('core'));
        document.getElementById('tab-btn-mobile').addEventListener('click', () => setLeftTab('mobile'));

        // ==========================================
        // 7. CORE TAB: GEMINI KEY, VOICE & MEMORY
        // ==========================================
        const geminiInput = document.getElementById('gemini-key-input');
        const keyStatusText = document.getElementById('key-status-text');

        function syncKeyUI() {
            geminiInput.value = appState.geminiKey;
            let hasKey = appState.geminiKey.trim().length > 6;
            if (hasNative() && typeof window.UltronNative.hasApiKey === 'function') {
                try { hasKey = hasKey || !!window.UltronNative.hasApiKey(); } catch {}
            }
            keyStatusText.textContent = hasKey ? 'READY' : 'NOT SET';
            keyStatusText.style.color = hasKey ? 'var(--accent)' : 'rgba(255,255,255,0.45)';
        }

        document.getElementById('toggle-key-vis').addEventListener('click', () => {
            geminiInput.type = geminiInput.type === 'password' ? 'text' : 'password';
        });

        document.getElementById('btn-save-key').addEventListener('click', () => {
            const key = geminiInput.value.trim();
            appState.geminiKey = key;
            if (hasNative() && typeof window.UltronNative.saveApiKey === 'function') {
                try { window.UltronNative.saveApiKey(key); } catch {}
            }
            saveState();
            syncKeyUI();
            showToast(key ? 'API KEY SAVED' : 'API KEY CLEARED');
        });

        // ElevenLabs voice (key + voice ids are stored natively on the phone only)
        const elStat = document.getElementById('eleven-status-text');
        function syncElevenUI() {
            let ok = false;
            if (hasNative() && typeof window.UltronNative.hasElevenLabs === 'function') {
                try { ok = !!window.UltronNative.hasElevenLabs(); } catch {}
            }
            elStat.textContent = ok ? 'READY' : 'NOT SET';
            elStat.style.color = ok ? 'var(--accent)' : 'rgba(255,255,255,0.45)';
        }
        document.getElementById('btn-save-eleven').addEventListener('click', () => {
            const k = document.getElementById('eleven-key-input');
            const m = document.getElementById('eleven-male-input');
            const f = document.getElementById('eleven-female-input');
            if (hasNative() && typeof window.UltronNative.saveElevenLabs === 'function') {
                try { window.UltronNative.saveElevenLabs(k.value.trim(), m.value.trim(), f.value.trim()); } catch {}
            }
            const set = !!k.value.trim();
            k.value = ''; m.value = ''; f.value = '';
            syncElevenUI();
            showToast(set ? 'ELEVENLABS SAVED' : 'ELEVENLABS CLEARED');
        });
        syncElevenUI();
        document.getElementById('btn-update-app').addEventListener('click', () => {
            if (hasNative() && typeof window.UltronNative.updateApp === 'function') {
                try { window.UltronNative.updateApp(); showToast('CHECKING UPDATE...'); } catch {}
            } else { showToast('UPDATE ONLY IN THE APP'); }
        });

        // Mute (left of mic) and live camera (right of mic)
        const muteBtn = document.getElementById('btn-mute');
        const camBtn = document.getElementById('btn-cam');
        function setMuteUI(on) { muteBtn.classList.toggle('on', !!on); }
        function setCamUI(on) { camBtn.classList.toggle('on', !!on); }
        muteBtn.addEventListener('click', () => {
            let on = !muteBtn.classList.contains('on');
            if (hasNative() && typeof window.UltronNative.toggleMute === 'function') {
                try { on = !!window.UltronNative.toggleMute(); } catch {}
            }
            setMuteUI(on);
            showToast(on ? 'VOICE MUTED' : 'VOICE ON');
        });
        let camPress = null, camLong = false;
        camBtn.addEventListener('pointerdown', () => {
            camLong = false;
            camPress = setTimeout(() => {
                camLong = true;
                if (hasNative() && typeof window.UltronNative.flipCamera === 'function') {
                    try { window.UltronNative.flipCamera(); showToast('CAMERA FLIPPED'); } catch {}
                }
            }, 600);
        });
        ['pointerup', 'pointerleave', 'pointercancel'].forEach(ev => camBtn.addEventListener(ev, () => clearTimeout(camPress)));
        camBtn.addEventListener('click', () => {
            if (camLong) { camLong = false; return; }
            if (hasNative() && typeof window.UltronNative.toggleCamera === 'function') {
                try {
                    const on = !!window.UltronNative.toggleCamera();
                    setCamUI(on);
                    if (on) showToast('LIVE CAMERA ON. Hold the button to flip.');
                } catch {}
            } else { showToast('CAMERA WORKS IN THE APP'); }
        });

        // Voice Core + Sliders
        const speedSlider = document.getElementById('voice-speed-slider');
        const volSlider = document.getElementById('voice-vol-slider');

        function syncVoiceUI(pushNative = false) {
            const isMale = appState.core === 'male';
            document.getElementById('active-core-badge').textContent = isMale ? 'ULTRON' : 'JOCASTA';
            document.getElementById('core-male-btn').classList.toggle('active', isMale);
            document.getElementById('core-female-btn').classList.toggle('active', !isMale);

            speedSlider.value = appState.voiceRate;
            volSlider.value = appState.voiceVolume;
            document.getElementById('voice-speed-val').textContent = `${Number(appState.voiceRate).toFixed(1)}x`;
            document.getElementById('voice-vol-val').textContent = `${appState.voiceVolume}%`;

            if (pushNative && hasNative() && typeof window.UltronNative.setVoice === 'function') {
                try { window.UltronNative.setVoice(appState.core, Number(appState.voiceRate), Number(appState.voiceVolume) / 100); } catch {}
            }
        }

        document.getElementById('core-male-btn').addEventListener('click', () => {
            appState.core = 'male';
            saveState();
            syncVoiceUI(true);
            showToast('ULTRON MALE CORE');
        });

        document.getElementById('core-female-btn').addEventListener('click', () => {
            appState.core = 'female';
            saveState();
            syncVoiceUI(true);
            showToast('JOCASTA FEMALE CORE');
        });

        speedSlider.addEventListener('input', () => {
            appState.voiceRate = parseFloat(speedSlider.value);
            saveState();
            syncVoiceUI(true);
        });

        volSlider.addEventListener('input', () => {
            appState.voiceVolume = parseInt(volSlider.value, 10);
            saveState();
            syncVoiceUI(true);
        });

        // Long-Term Memory
        const memoryToggle = document.getElementById('memory-toggle');
        const memoryListEl = document.getElementById('memory-list');
        const newMemoryInput = document.getElementById('new-memory-input');

        function renderMemories() {
            memoryToggle.checked = appState.memoryEnabled;
            memoryListEl.innerHTML = '';
            if (!appState.memories.length) {
                memoryListEl.innerHTML = '<div class="empty-hint">No stored memories.</div>';
                return;
            }
            appState.memories.forEach(item => {
                const row = document.createElement('div');
                row.className = `list-row${appState.memoryEnabled ? '' : ' dimmed'}`;
                row.innerHTML = `
                    <span class="list-text">${esc(item.text)}</span>
                    <button class="del-btn" data-id="${esc(item.id)}" aria-label="Delete">✕</button>
                `;
                row.querySelector('.del-btn').addEventListener('click', () => {
                    appState.memories = appState.memories.filter(m => m.id !== item.id);
                    if (hasNative() && typeof window.UltronNative.deleteMemory === 'function') {
                        try { window.UltronNative.deleteMemory(item.id); } catch {}
                    }
                    saveState();
                    renderMemories();
                });
                memoryListEl.appendChild(row);
            });
        }

        memoryToggle.addEventListener('change', () => {
            appState.memoryEnabled = memoryToggle.checked;
            if (hasNative() && typeof window.UltronNative.setMemoryEnabled === 'function') {
                try { window.UltronNative.setMemoryEnabled(appState.memoryEnabled); } catch {}
            }
            saveState();
            renderMemories();
            showToast(`MEMORY ${appState.memoryEnabled ? 'ENABLED' : 'DISABLED'}`);
        });

        function addMemoryItem(valOverride = null) {
            const val = (valOverride !== null ? valOverride : newMemoryInput.value).trim();
            if (!val) return;
            appState.memories.unshift({ id: 'm_' + Date.now(), text: val });
            if (hasNative() && typeof window.UltronNative.addMemory === 'function') {
                try { window.UltronNative.addMemory(val); } catch {}
            }
            if (valOverride === null) newMemoryInput.value = '';
            saveState();
            renderMemories();
            showToast('MEMORY SAVED');
        }

        document.getElementById('btn-add-memory').addEventListener('click', () => addMemoryItem());
        newMemoryInput.addEventListener('keydown', e => { if (e.key === 'Enter') addMemoryItem(); });

        document.getElementById('btn-export-memory').addEventListener('click', () => {
            const ta = document.createElement('textarea');
            ta.value = JSON.stringify(appState.memories, null, 2);
            document.body.appendChild(ta);
            ta.select();
            try { document.execCommand('copy'); } catch {}
            document.body.removeChild(ta);
            showToast('MEMORY JSON COPIED');
        });

        document.getElementById('btn-purge-memory').addEventListener('click', () => {
            openModal({
                title: 'Purge All Memory',
                desc: 'Saari saved Long-Term Memories permanently delete karein?',
                confirmText: 'Purge',
                onConfirm: () => {
                    appState.memories = [];
                    if (hasNative() && typeof window.UltronNative.clearMemories === 'function') {
                        try { window.UltronNative.clearMemories(); } catch {}
                    }
                    saveState();
                    renderMemories();
                    showToast('MEMORY PURGED');
                }
            });
        });

        // ==========================================
        // 8. MOBILE TAB: 12 CONTROLS, NOTES & LOGS
        // ==========================================
        function addExecLog(command, engine) {
            const time = new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
            appState.execLogs.unshift({ command, engine, time });
            appState.execLogs = appState.execLogs.slice(0, 15);
            saveState();
            renderExecLogs();
        }

        function renderExecLogs() {
            const el = document.getElementById('exec-log-list');
            el.innerHTML = '';
            if (!appState.execLogs.length) {
                el.innerHTML = '<div class="empty-hint">No tasks executed yet.</div>';
                return;
            }
            appState.execLogs.forEach(log => {
                const row = document.createElement('div');
                row.className = 'list-row';
                row.innerHTML = `
                    <span class="list-text" style="white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${esc(log.command)}</span>
                    <span class="log-badge font-mono">${esc(log.engine)}</span>
                    <span class="log-time font-mono">${esc(log.time)}</span>
                `;
                el.appendChild(row);
            });
        }

        document.getElementById('btn-clear-logs').addEventListener('click', () => {
            appState.execLogs = [];
            saveState();
            renderExecLogs();
            showToast('LOG CLEARED');
        });

        function renderMobileControls() {
            const grid = document.getElementById('mobile-controls-grid');
            grid.innerHTML = '';
            MOBILE_CONTROLS.forEach(c => {
                const isActive = c.id === 'torch' && appState.torchOn;
                const btn = document.createElement('button');
                btn.className = `ctrl-btn${isActive ? ' active' : ''}`;
                btn.innerHTML = `<span style="font-size:15px;">${c.icon}</span><span>${c.label}</span>`;
                btn.addEventListener('click', () => handleMobileControl(c.id));
                grid.appendChild(btn);
            });
        }

        const hiddenFileInput = document.getElementById('hidden-file-input');
        hiddenFileInput.addEventListener('change', e => {
            const f = e.target.files?.[0];
            if (f) {
                addExecLog(`File: ${f.name}`, 'LOCAL');
                speakResponse(`File selected: ${f.name}`, 'LOCAL');
            }
        });

        function handleMobileControl(id) {
            if (id === 'launchApp') {
                openModal({
                    title: 'Launch App',
                    desc: 'App ka naam likho (e.g. YouTube, WhatsApp):',
                    withInput: true,
                    placeholder: 'YouTube',
                    confirmText: 'Launch',
                    onConfirm: val => { if (val) { closeDrawers(); executeCommand(`open ${val}`); } }
                });
                return;
            }
            if (id === 'alarm') {
                openModal({
                    title: 'Set Alarm',
                    desc: 'Time enter karo (HH:MM):',
                    withInput: true,
                    placeholder: '07:30',
                    confirmText: 'Set',
                    onConfirm: val => { if (val) { closeDrawers(); executeCommand(`set alarm ${val}`); } }
                });
                return;
            }
            if (id === 'openUrl') {
                openModal({
                    title: 'Open Browser',
                    desc: 'Website address enter karo:',
                    withInput: true,
                    placeholder: 'google.com',
                    confirmText: 'Open',
                    onConfirm: val => {
                        if (!val) return;
                        closeDrawers();
                        if (hasNative() && typeof window.UltronNative.executeControl === 'function') {
                            window.UltronNative.executeControl('open_url', val);
                            addExecLog(`URL: ${val}`, 'NATIVE');
                        } else {
                            const url = val.startsWith('http') ? val : 'https://' + val;
                            window.open(url, '_blank');
                            addExecLog(`URL: ${val}`, 'WEB');
                            speakResponse(`${val} browser mein open kar diya hai.`, 'WEB');
                        }
                    }
                });
                return;
            }
            if (id === 'torch') {
                appState.torchOn = !appState.torchOn;
                saveState();
                renderMobileControls();
                closeDrawers();
                executeCommand(appState.torchOn ? 'torch on' : 'torch off');
                return;
            }
            if (id === 'pickFile') {
                if (hasNative() && typeof window.UltronNative.executeControl === 'function') {
                    closeDrawers();
                    window.UltronNative.executeControl('pick_file', '');
                    addExecLog('Pick File', 'NATIVE');
                } else {
                    hiddenFileInput.click();
                }
                return;
            }
            if (id === 'share') {
                const text = appState.lastReply || 'ULTRON Hybrid AI Assistant';
                closeDrawers();
                if (hasNative() && typeof window.UltronNative.executeControl === 'function') {
                    window.UltronNative.executeControl('share', text);
                    addExecLog('Share Reply', 'NATIVE');
                    showToast('SHARE OPENED');
                } else {
                    const ta = document.createElement('textarea');
                    ta.value = text;
                    document.body.appendChild(ta);
                    ta.select();
                    try { document.execCommand('copy'); } catch {}
                    document.body.removeChild(ta);
                    addExecLog('Share Copy', 'WEB');
                    showToast('COPIED TO CLIPBOARD');
                }
                return;
            }

            const cmdMap = {
                battery: 'battery',
                camera: 'open camera',
                gallery: 'open gallery',
                wifi: 'wifi',
                bluetooth: 'bluetooth',
                notifications: 'notifications'
            };
            closeDrawers();
            executeCommand(cmdMap[id] || id);
        }

        // Quick Command Bar
        const cmdInput = document.getElementById('mobile-cmd-input');
        function runQuickCommand() {
            const val = cmdInput.value.trim();
            if (!val) return;
            cmdInput.value = '';
            closeDrawers();
            executeCommand(val);
        }
        document.getElementById('btn-run-cmd').addEventListener('click', runQuickCommand);
        cmdInput.addEventListener('keydown', e => { if (e.key === 'Enter') runQuickCommand(); });

        // Local Notes
        const notesListEl = document.getElementById('notes-list');
        const newNoteInput = document.getElementById('new-note-input');

        function renderNotes() {
            notesListEl.innerHTML = '';
            if (!appState.notes.length) {
                notesListEl.innerHTML = '<div class="empty-hint">No offline notes.</div>';
                return;
            }
            appState.notes.forEach(note => {
                const row = document.createElement('div');
                row.className = 'list-row';
                row.innerHTML = `
                    <span class="list-text">${esc(note.text)}</span>
                    <button class="del-btn" aria-label="Delete Note">✕</button>
                `;
                row.querySelector('.del-btn').addEventListener('click', () => {
                    appState.notes = appState.notes.filter(n => n.id !== note.id);
                    saveState();
                    renderNotes();
                });
                notesListEl.appendChild(row);
            });
        }

        function addNote() {
            const val = newNoteInput.value.trim();
            if (!val) return;
            appState.notes.unshift({ id: 'n_' + Date.now(), text: val });
            newNoteInput.value = '';
            saveState();
            renderNotes();
            showToast('NOTE SAVED');
        }
        document.getElementById('btn-add-note').addEventListener('click', addNote);
        newNoteInput.addEventListener('keydown', e => { if (e.key === 'Enter') addNote(); });

        // ==========================================
        // 9. SETTINGS DRAWER: PERMISSIONS
        // ==========================================
        function renderPermissions() {
            const list = document.getElementById('permissions-list');
            list.innerHTML = '';
            PERMISSION_DEFS.forEach(p => {
                const row = document.createElement('div');
                row.className = 'list-row';
                if (p.type === 'grant') {
                    row.innerHTML = `
                        <span class="list-text">${p.label}</span>
                        <button class="btn-outline font-hud" style="padding:4px 10px;">Grant</button>
                    `;
                    row.querySelector('button').addEventListener('click', () => {
                        if (hasNative() && typeof window.UltronNative.requestPermission === 'function') {
                            try { window.UltronNative.requestPermission('all'); } catch {}
                        }
                        showToast('PERMISSIONS SETTINGS');
                    });
                } else {
                    row.innerHTML = `
                        <span class="list-text">${p.label}</span>
                        <label class="switch">
                            <input type="checkbox" ${appState.permissions[p.id] ? 'checked' : ''}>
                            <span class="switch-track"></span>
                        </label>
                    `;
                    row.querySelector('input').addEventListener('change', e => {
                        const enabled = e.target.checked;
                        appState.permissions[p.id] = enabled;
                        saveState();
                        if (hasNative() && typeof window.UltronNative.requestPermission === 'function' && enabled) {
                            try { window.UltronNative.requestPermission(p.id); } catch {}
                        }
                        showToast(`${p.id.toUpperCase()} ${enabled ? 'ON' : 'OFF'}`);
                    });
                }
                list.appendChild(row);
            });
        }

        // ==========================================
        // 10. VOICE ENGINE, BACK CIRCLE & ANDROID CALLBACKS
        // ==========================================
        const appShell = document.getElementById('app-shell');
        const btnMic = document.getElementById('btn-mic');
        const captionPill = document.getElementById('caption-pill');
        const captionState = document.getElementById('caption-state');
        const captionEngine = document.getElementById('caption-engine');
        const captionText = document.getElementById('caption-text');

        function clearVoiceTimers() {
            voiceTimers.forEach(t => clearTimeout(t));
            voiceTimers = [];
            clearTimeout(captionHideTimer);
            if (activeRecognition) {
                try { activeRecognition.abort(); } catch {}
                activeRecognition = null;
            }
            if ('speechSynthesis' in window) {
                try { window.speechSynthesis.cancel(); } catch {}
            }
        }

        function setVoicePhase(state, text = '', engine = '') {
            voicePhase = state;
            const isActive = state !== 'idle' || micOn;
            window.__uPhase = state; window.__uHeld = micOn;

            // STRICT MIC-ONLY BACK CIRCLE CONTROL
            appShell.classList.toggle('mic-active', isActive);

            if (isActive || text) {
                captionState.textContent = state === 'idle' ? 'ULTRON' : state.toUpperCase();
                if (engine) {
                    captionEngine.textContent = engine;
                    captionEngine.classList.add('show');
                } else {
                    captionEngine.classList.remove('show');
                }
                captionText.textContent = text;
                captionPill.classList.add('visible');
            } else {
                captionPill.classList.remove('visible');
            }
        }

        captionPill.addEventListener('click', () => {
            clearVoiceTimers();
            if (hasNative() && typeof window.UltronNative.stopMic === 'function') {
                try { window.UltronNative.stopMic(); } catch {}
            }
            setVoicePhase('idle');
        });

        // Exposed Android WebView Callbacks
        window.onVoiceState = function(payload = {}) {
            const st = (payload.state || 'idle').toLowerCase();
            if (st === 'muted' || st === 'unmuted') { setMuteUI(st === 'muted'); return; }
            if (st === 'cam_on' || st === 'cam_off') { setCamUI(st === 'cam_on'); return; }
            if (st === 'mic_on') { micOn = true; setVoicePhase('listening', ''); return; }
            if (st === 'mic_off') { micOn = false; setVoicePhase('idle', ''); return; }
            const txt = payload.transcript
                ? `"${payload.transcript}"`
                : (st === 'listening' ? 'Listening...' : '');
            setVoicePhase(st, txt, 'NATIVE');
        };

        window.onUltronResponse = function(payload = {}) {
            const reply = payload.reply || '';
            const eng = payload.engine || 'HYBRID';
            appState.lastReply = reply;
            saveState();
            updateNetworkUI(payload.online);
            addExecLog(payload.action && payload.action !== 'NONE' ? payload.action : reply.slice(0, 26), eng);
            setVoicePhase('speaking', reply, eng);
        };

        window.onMemoryAdded = function(text) { if (text) addMemoryItem(text); };
        window.onToast = function(msg) { showToast(String(msg || '')); };

        window.onPermissionUpdate = function(payload = {}) {
            if (!payload.permission) return;
            appState.permissions[payload.permission] = !!payload.granted;
            saveState();
            renderPermissions();
            showToast(`${payload.permission.toUpperCase()} ${payload.granted ? 'GRANTED' : 'DENIED'}`);
        };

        // Speech Output + Auto-Return to Idle
        function speakResponse(text, engine = 'ULTRON') {
            appState.lastReply = text;
            saveState();
            setVoicePhase('speaking', text, engine);

            const finish = () => {
                voiceTimers.push(setTimeout(() => {
                    if (voicePhase === 'speaking') {
                        setVoicePhase('idle', text, engine);
                        captionHideTimer = setTimeout(() => {
                            if (voicePhase === 'idle') captionPill.classList.remove('visible');
                        }, 2200);
                    }
                }, 600));
            };

            if ('speechSynthesis' in window) {
                try {
                    window.speechSynthesis.cancel();
                    const u = new SpeechSynthesisUtterance(text);
                    u.lang = 'hi-IN';
                    u.rate = Number(appState.voiceRate) || 1.0;
                    u.volume = Math.max(0, Math.min(1, (Number(appState.voiceVolume) || 100) / 100));
                    u.pitch = appState.core === 'male' ? 0.82 : 1.18;
                    u.onend = finish;
                    u.onerror = finish;
                    window.speechSynthesis.speak(u);
                    voiceTimers.push(setTimeout(() => {
                        if (voicePhase === 'speaking') finish();
                    }, Math.max(3800, text.length * 68)));
                    return;
                } catch {}
            }
            voiceTimers.push(setTimeout(finish, 3400));
        }

        async function executeCommand(rawText) {
            const text = rawText.trim();
            if (!text) return;

            // Route to Android Native HybridBrain if inside APK
            if (hasNative() && typeof window.UltronNative.sendText === 'function') {
                setVoicePhase('thinking', `"${text}"`, 'NATIVE');
                window.UltronNative.sendText(text);
                return;
            }

            const lower = text.toLowerCase();

            // Local "remember ..." command
            if (lower.startsWith('remember ') || lower.startsWith('yaad rakhna ')) {
                const fact = text.substring(text.indexOf(' ') + 1).trim();
                if (appState.memoryEnabled) {
                    addMemoryItem(fact);
                    addExecLog('Save Memory', 'LOCAL');
                    speakResponse(`Memory mein save kar liya hai: ${fact}`, 'LOCAL');
                } else {
                    speakResponse('Long-Term Memory abhi disabled hai.', 'LOCAL');
                }
                return;
            }

            // Battery check
            if (lower.includes('battery')) {
                if (navigator.getBattery) {
                    try {
                        const b = await navigator.getBattery();
                        const msg = `Battery ${Math.round(b.level * 100)}% hai aur ${b.charging ? 'charging par hai' : 'discharging par hai'}.`;
                        addExecLog('Battery Check', 'LOCAL');
                        speakResponse(msg, 'LOCAL');
                        return;
                    } catch {}
                }
                addExecLog('Battery Check', 'PREVIEW');
                speakResponse('Battery telemetry runs natively inside the Android APK.', 'PREVIEW');
                return;
            }

            // Honest Android-only hardware intents in browser preview
            const nativeKeywords = ['open ', 'torch', 'wifi', 'wi-fi', 'bluetooth', 'camera', 'gallery', 'alarm', 'notifications', 'pick file'];
            if (nativeKeywords.some(k => lower.includes(k))) {
                addExecLog(text, 'APK_ONLY');
                speakResponse(`"${text}" runs natively via Android Intents inside the compiled ULTRON APK.`, 'PREVIEW');
                return;
            }

            // Online Gemini 2.5 Flash API if key is set
            setVoicePhase('thinking', `"${text}"`, 'GEMINI');
            if (appState.geminiKey && appState.geminiKey.trim().length > 6 && navigator.onLine) {
                try {
                    const memText = (appState.memoryEnabled && appState.memories.length)
                        ? `User memory: ${appState.memories.map(m => m.text).join('; ')}.`
                        : '';
                    const persona = appState.core === 'male'
                        ? 'You are ULTRON, a concise, sharp hybrid Android AI assistant. Reply briefly in Hinglish or English.'
                        : 'You are JOCASTA, a concise female AI assistant core. Reply briefly in Hinglish or English.';
                    const res = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=${encodeURIComponent(appState.geminiKey.trim())}`, {
                        method: 'POST',
                        headers: { 'Content-Type': 'application/json' },
                        body: JSON.stringify({
                            contents: [{ parts: [{ text: `${persona} ${memText}\nUser: ${text}` }] }]
                        })
                    });
                    const data = await res.json();
                    const reply = data?.candidates?.[0]?.content?.parts?.[0]?.text;
                    if (reply) {
                        addExecLog(text.slice(0, 24), 'GEMINI');
                        speakResponse(reply.trim(), 'GEMINI');
                        return;
                    }
                } catch {}
            }

            // Fallback Ultron Voice Response
            const pool = ULTRON_FALLBACK_REPLIES[appState.core] || ULTRON_FALLBACK_REPLIES.male;
            const fallback = pool[Math.floor(Math.random() * pool.length)];
            addExecLog(text.slice(0, 24), 'LOCAL');
            speakResponse(fallback, 'LOCAL');
        }

        // RELIABLE MIC BUTTON INTERACTION
        btnMic.addEventListener('click', () => {
            if (!appState.permissions.mic) {
                showToast('ENABLE MIC IN SETTINGS');
                return;
            }

            if (micOn || voicePhase !== 'idle') {
                micOn = false;
                clearVoiceTimers();
                if (hasNative() && typeof window.UltronNative.stopMic === 'function') {
                    try { window.UltronNative.stopMic(); } catch {}
                }
                setVoicePhase('idle');
                return;
            }

            clearVoiceTimers();
            if (hasNative()) micOn = true;
            setVoicePhase('listening', 'Listening... Speak now', hasNative() ? 'NATIVE' : 'VOICE');

            if (hasNative() && typeof window.UltronNative.startMic === 'function') {
                window.UltronNative.startMic();
                return;
            }

            let captured = false;
            const SpeechRec = window.SpeechRecognition || window.webkitSpeechRecognition;
            if (SpeechRec) {
                try {
                    activeRecognition = new SpeechRec();
                    activeRecognition.lang = 'hi-IN';
                    activeRecognition.interimResults = false;
                    activeRecognition.onresult = (e) => {
                        captured = true;
                        clearVoiceTimers();
                        const transcript = e.results[0][0].transcript;
                        executeCommand(transcript);
                    };
                    activeRecognition.onerror = () => {
                        activeRecognition = null;
                    };
                    activeRecognition.start();
                } catch {
                    activeRecognition = null;
                }
            }

            voiceTimers.push(setTimeout(() => {
                if (!captured && voicePhase === 'listening') {
                    if (activeRecognition) {
                        try { activeRecognition.stop(); } catch {}
                        activeRecognition = null;
                    }
                    setVoicePhase('thinking', 'Analyzing voice input...', appState.geminiKey ? 'GEMINI' : 'ULTRON');
                    voiceTimers.push(setTimeout(() => {
                        if (voicePhase === 'thinking') {
                            executeCommand('Status report');
                        }
                    }, 950));
                }
            }, 4000));
        });

        // ==========================================
        // 11. BOOTSTRAP
        // ==========================================
        window.onload = () => {
            initEmbers();
            animateEmbers();
            applyThemeColor(appState.themeHex, appState.themeName, true);
            setLeftTab('core');
            updateNetworkUI();
            syncKeyUI();
            syncVoiceUI(false);
            renderMemories();
            renderMobileControls();
            renderNotes();
            renderExecLogs();
            renderPermissions();
        };


// ==========================================
// WAVEFORM LINE: flat when idle, zig-zag with sound when mic is on
// ==========================================
(function () {
    const cv = document.getElementById('wave-line');
    if (!cv) return;
    const ctx = cv.getContext('2d');
    const W = cv.width, H = cv.height, N = 56;
    let level = 0, target = 0, lastSample = 0;
    const pts = new Array(N).fill(0);

    window.onAudioLevel = function (v) {
        target = Math.max(0, Math.min(1, Number(v) || 0));
        lastSample = performance.now();
    };

    function accent() {
        return getComputedStyle(document.documentElement).getPropertyValue('--accent').trim() || '#ff1e2e';
    }

    function frame(t) {
        let ph = window.__uPhase || 'idle';
        if (ph === 'idle' && window.__uHeld) ph = 'listening';
        let tgt = 0;
        if (ph === 'listening') {
            const native = (typeof hasNative === 'function') && hasNative();
            tgt = native ? ((t - lastSample < 400) ? target : 0.04)
                         : 0.2 + 0.4 * Math.abs(Math.sin(t / 110) * Math.sin(t / 47));
        } else if (ph === 'speaking') {
            tgt = 0.35 + 0.45 * Math.abs(Math.sin(t / 140) * Math.sin(t / 57 + 1));
        } else if (ph === 'thinking') {
            tgt = 0.12 + 0.08 * Math.sin(t / 180);
        }
        level += (tgt - level) * 0.35;

        ctx.clearRect(0, 0, W, H);
        const mid = H / 2;
        const col = accent();
        ctx.lineWidth = 3;
        ctx.lineJoin = 'miter';
        ctx.strokeStyle = col;
        ctx.shadowColor = col;
        ctx.shadowBlur = level > 0.03 ? 14 : 0;
        ctx.globalAlpha = ph === 'idle' ? 0.55 : 1;
        ctx.beginPath();
        for (let i = 0; i < N; i++) {
            const x = 6 + (W - 12) * i / (N - 1);
            const env = Math.pow(Math.sin(Math.PI * i / (N - 1)), 1.2);
            const dir = (i % 2 === 0) ? 1 : -1;
            const want = dir * level * (mid - 6) * env * (0.45 + 0.55 * Math.random());
            pts[i] += (want - pts[i]) * 0.6;
            const y = mid + (level < 0.02 ? 0 : pts[i]);
            if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
        }
        ctx.stroke();
        requestAnimationFrame(frame);
    }
    requestAnimationFrame(frame);
})();
