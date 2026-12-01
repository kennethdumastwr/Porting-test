/*
 * Touch-button overlay for the Buckshot Roulette (Scratch / TurboWarp) port.
 * MainActivity injects this after the game page loads.
 *
 * Edit BUTTONS to add, move or remove buttons (rebuild the APK afterwards).
 * Position with left/right/top/bottom in CSS px (safe-area insets are added automatically).
 *
 * Action types:
 *   { type: 'key',       key: ' ', code: 'Space', keyCode: 32 }
 *        -> key is held down while the button is held
 *   { type: 'tap',       x: 0, y: 0 }
 *        -> presses the mouse at Scratch stage coords (x -240..240, y -180..180); held while button is held
 *   { type: 'broadcast', name: 'reloadmessage' }
 *        -> runs every "when I receive <name>" script (advanced; can desync game state)
 *   { type: 'call',      fn: () => { ... } }
 *        -> run any JS on press
 *
 * Plain taps on the game itself already work (the game is mouse/tap driven); these buttons are extras.
 */
(function () {
  'use strict';
  if (window.__tc) return;

  /* ============================ EDIT HERE ============================ */
  const BUTTONS = [
    // Waiver screen asks for the SPACE key.
    { label: 'SPACE', right: 24, bottom: 24, size: 78,
      action: { type: 'key', key: ' ', code: 'Space', keyCode: 32 } },

    // Examples (uncomment / change as needed):
    // { label: 'TAP',    left: 24,  bottom: 24, size: 78, action: { type: 'tap', x: 0, y: 0 } },
    // { label: 'RELOAD', left: 118, bottom: 24, size: 78, action: { type: 'broadcast', name: 'reloadmessage' } },
  ];
  const SHOW_MENU_BUTTON = true;   // small button, top-right, opens the app menu
  /* =================================================================== */

  // ---------- helpers ----------
  const store = {
    get(k) { try { return localStorage.getItem(k); } catch (e) { return null; } },
    set(k, v) { try { localStorage.setItem(k, v); } catch (e) { /* ignore */ } }
  };

  function vm() {
    try { return scaffolding.vm; } catch (e) { return null; }   // `scaffolding` is a page-level const
  }

  function fireKey(type, a) {
    document.dispatchEvent(new KeyboardEvent(type, {
      key: a.key, code: a.code || '', keyCode: a.keyCode || 0, which: a.keyCode || 0,
      bubbles: true, cancelable: true
    }));
  }

  function stageCanvas() {
    let best = null, area = 0;
    document.querySelectorAll('canvas').forEach(function (c) {
      const r = c.getBoundingClientRect();
      if (r.width * r.height > area) { area = r.width * r.height; best = c; }
    });
    return best;
  }

  function stageToClient(sx, sy) {
    const c = stageCanvas();
    if (!c) return null;
    const r = c.getBoundingClientRect();
    let w = 480, h = 360;
    const v = vm();
    if (v && v.runtime) { w = v.runtime.stageWidth || 480; h = v.runtime.stageHeight || 360; }
    return { target: c, x: r.left + (sx / w + 0.5) * r.width, y: r.top + (0.5 - sy / h) * r.height };
  }

  function mouse(type, p, buttons) {
    p.target.dispatchEvent(new MouseEvent(type, {
      bubbles: true, cancelable: true, view: window,
      clientX: p.x, clientY: p.y, button: 0, buttons: buttons
    }));
  }

  function broadcast(name) {
    const v = vm();
    if (!v) { console.warn('[touch-controls] VM not ready'); return; }
    v.runtime.startHats('event_whenbroadcastreceived', { BROADCAST_OPTION: name });
  }

  function makeAction(a) {
    switch (a.type) {
      case 'key':
        return { down: function () { fireKey('keydown', a); }, up: function () { fireKey('keyup', a); } };
      case 'tap': {
        let p = null;
        return {
          down: function () {
            p = stageToClient(a.x, a.y);
            if (!p) return;
            mouse('mousemove', p, 0);
            mouse('mousedown', p, 1);
          },
          up: function () { if (p) { mouse('mouseup', p, 0); p = null; } }
        };
      }
      case 'broadcast':
        return { down: function () { broadcast(a.name); }, up: function () {} };
      case 'call':
        return { down: function () { a.fn(); }, up: function () {} };
      default:
        return { down: function () {}, up: function () {} };
    }
  }

  // ---------- UI ----------
  const style = document.createElement('style');
  style.textContent =
    '#tc-root{position:fixed;inset:0;z-index:2147483647;pointer-events:none;}' +
    '.tc-btn{position:absolute;pointer-events:auto;border-radius:50%;box-sizing:border-box;' +
    'border:2px solid rgba(255,255,255,.55);background:rgba(20,20,20,.45);color:#fff;' +
    'font:bold 13px sans-serif;display:flex;align-items:center;justify-content:center;' +
    'text-align:center;user-select:none;-webkit-user-select:none;-webkit-touch-callout:none;' +
    '-webkit-tap-highlight-color:transparent;touch-action:none;}' +
    '.tc-btn.on{background:rgba(255,255,255,.45);}' +
    '#tc-root.tc-hidden .tc-game{display:none;}';
  document.head.appendChild(style);

  const rootEl = document.createElement('div');
  rootEl.id = 'tc-root';
  document.body.appendChild(rootEl);

  function place(el, cfg) {
    ['left', 'right', 'top', 'bottom'].forEach(function (side) {
      if (typeof cfg[side] === 'number') {
        el.style[side] = 'calc(' + cfg[side] + 'px + env(safe-area-inset-' + side + ', 0px))';
      }
    });
  }

  function addButton(cfg, onDown, onUp, extraClass) {
    const el = document.createElement('div');
    el.className = 'tc-btn ' + (extraClass || '');
    el.textContent = cfg.label || '';
    const size = cfg.size || 72;
    el.style.width = size + 'px';
    el.style.height = size + 'px';
    place(el, cfg);

    let active = false;
    el.addEventListener('pointerdown', function (e) {
      e.preventDefault(); e.stopPropagation();
      try { el.setPointerCapture(e.pointerId); } catch (err) { /* ignore */ }
      if (active) return;
      active = true; el.classList.add('on'); onDown();
    });
    function release(e) {
      e.preventDefault(); e.stopPropagation();
      if (!active) return;
      active = false; el.classList.remove('on'); onUp();
    }
    el.addEventListener('pointerup', release);
    el.addEventListener('pointercancel', release);

    // keep the game's own touch listeners from also seeing presses on our buttons
    ['touchstart', 'touchmove', 'touchend', 'touchcancel'].forEach(function (t) {
      el.addEventListener(t, function (e) {
        e.stopPropagation();
        if (e.cancelable) e.preventDefault();
      }, { passive: false });
    });

    rootEl.appendChild(el);
    return el;
  }

  BUTTONS.forEach(function (cfg) {
    const act = makeAction(cfg.action || {});
    addButton(cfg, act.down, act.up, 'tc-game');
  });

  if (SHOW_MENU_BUTTON) {
    addButton({ label: '\u2630', right: 10, top: 10, size: 44 }, function () {
      if (window.Android && window.Android.openMenu) window.Android.openMenu();
    }, function () {});
  }

  function setHidden(h) {
    rootEl.classList.toggle('tc-hidden', h);
    store.set('tc_hidden', h ? '1' : '0');
  }
  setHidden(store.get('tc_hidden') === '1');

  window.__tc = {
    toggle: function () { setHidden(!rootEl.classList.contains('tc-hidden')); },
    show: function () { setHidden(false); },
    hide: function () { setHidden(true); }
  };
})();
