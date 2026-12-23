// Home page: the question box, the model picker and the colour block.
(function () {
  const t = (k) => i18n.t(k);
  const plain = (s) => s.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '');
  const still = matchMedia('(prefers-reduced-motion: reduce)');
  const el = (tag, cls, text) => {
    const n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text) n.textContent = text;
    return n;
  };

  /* ---------- The question box: answers are in the page (q.* in i18n), nothing is sent ---------- */
  const form = document.getElementById('ask');
  const input = document.getElementById('ask-input');
  const log = document.getElementById('ask-log');
  const chips = Array.from(document.querySelectorAll('#ask-chips .chip'));
  let run = 0; // a new question stops the previous answer

  // the answer that shares the most words with the question; its own keywords count double
  function match(question) {
    const words = plain(question).split(/[^a-z0-9]+/).filter((w) => w.length > 2);
    const same = (list, w) => list.some((x) => x === w || (w.length > 4 && x.length > 4 && x.slice(0, 5) === w.slice(0, 5)));
    let best = null, top = 0;
    chips.forEach((c) => {
      const id = c.dataset.q;
      const keys = plain(t('q.' + id + '.k')).split(' ');
      const asked = plain(t('q.' + id + '.q')).split(/[^a-z0-9]+/).filter((w) => w.length > 3);
      const score = words.reduce((n, w) => n + (same(keys, w) ? 2 : 0) + (same(asked, w) ? 1 : 0), 0);
      if (score > top) { top = score; best = c; }
    });
    return top > 1 ? best : null;
  }

  function answer(question, chip) {
    const mine = ++run;
    const text = chip ? t('q.' + chip.dataset.q + '.a') : t('ask.none');
    const q = el('p', 'ask-me');
    q.append(el('span', '', question));
    const a = el('div', 'ask-answer');
    const p = el('p');
    const link = el('a', 'ask-link', t(chip ? 'ask.more' : 'ask.none_link'));
    link.href = chip ? chip.dataset.link : 'help.html?q=' + encodeURIComponent(question);
    a.append(p);
    log.replaceChildren(q, a);
    log.hidden = false;
    PicoFace.mood('thinking');
    const words = text.split(/(?<=\s)/);
    const end = () => { a.append(link); PicoFace.mood(chip ? 'happy' : null); setTimeout(() => { if (mine === run) PicoFace.mood(null); }, 2400); };
    if (still.matches) { p.textContent = text; end(); return; }
    // the whole answer is laid out at once, then its words appear: the page does not move while it is written
    const spans = words.map((w) => { const s = el('span', 'word', w); p.append(s); return s; });
    let i = 0;
    const step = () => {
      if (mine !== run) return;
      spans.slice(i, i + 2).forEach((s) => s.classList.add('is-in'));
      i += 2;
      if (i < spans.length) setTimeout(step, 45); else end();
    };
    setTimeout(step, 420);
  }

  form.addEventListener('submit', (e) => {
    e.preventDefault();
    const q = input.value.trim();
    if (!q) { input.focus(); return; }
    answer(q, match(q));
    input.value = '';
  });
  chips.forEach((c) => c.addEventListener('click', () => answer(c.textContent.trim(), c)));

  /* ---------- Which model for my device: the rule of the app (domain/ModelFit.kt) and its catalogue ----------
     need = weights + 400 MB for the engine + 100 KB for each of the 4096 tokens of a usual conversation. */
  const RAM = [2, 3, 4, 6, 8, 12, 16, 24, 32, 64];
  // name, maker, size of the file in MB, reads images, part that stays on the disk in MB, mixture of experts
  const MODELS = [
    ['Qwen3 0.6B', 'Alibaba', 400], ['Gemma 3 1B', 'Google', 810], ['Qwen3 1.7B', 'Alibaba', 1110],
    ['SmolVLM2 2.2B', 'Hugging Face', 1800, 1], ['Llama 3.2 3B', 'Meta', 2020], ['Qwen3 4B 2507', 'Alibaba', 2500],
    ['Gemma 3 4B Vision', 'Google', 2500, 1], ['Gemma 4 E2B', 'Google', 3430], ['Gemma 4 E4B', 'Google', 4750, 1],
    ['Qwen3 8B', 'Alibaba', 5030], ['Qwen3.5 9B', 'Alibaba', 5420, 1], ['Gemma 4 12B', 'Google', 6790, 1],
    ['Ministral 3 14B', 'Mistral AI', 7860, 1], ['gpt-oss 20B', 'OpenAI', 11060, 0, 0, 1],
    ['Qwen3.8 27B', 'Alibaba', 15830, 1], ['Gemma 4 26B', 'Google', 16120, 1, 0, 1],
    ['Qwen4 35B', 'Alibaba', 33570, 1, 10960, 1], ['gpt-oss 120B', 'OpenAI', 59890, 0, 0, 1],
  ].map(([name, maker, mb, vision, lazy, moe]) => ({ name, maker, mb, vision, lazy: lazy || 0, moe }));
  const fit = document.getElementById('fit');
  const range = document.getElementById('fit-ram');
  const out = document.getElementById('fit-out');
  const result = document.getElementById('fit-result');
  let kind = 'phone';

  const gb = (mb) => new Intl.NumberFormat(i18n.lang, { maximumFractionDigits: 1 }).format(mb / 1000);
  function card(m, big) {
    const c = el('div', big ? 'fit-best' : 'fit-other');
    if (big) c.append(el('small', '', t('fit.best')));
    c.append(el('strong', '', m.name));
    const facts = [m.maker, t('fit.size').replace('{n}', gb(m.mb)), m.vision ? t('fit.vision') : ''];
    c.append(el('span', '', facts.filter(Boolean).join(', ')));
    return c;
  }
  function pick() {
    const ram = RAM[+range.value];
    out.textContent = t('fit.gb').replace('{n}', ram);
    range.style.setProperty('--at', (range.value / (RAM.length - 1)) * 100 + '%');
    const room = (kind === 'phone' ? ram * 0.6 : Math.max(ram * 0.7, ram - 8)) * 1024;
    const good = MODELS.filter((m) => m.mb - m.lazy + 400 + 400 <= room);
    // the advised one stays fast enough: the very big ones are only advised when a part of them works at a time
    const quick = good.filter((m) => m.mb <= (kind === 'phone' ? 5100 : 5500) || (kind !== 'phone' && m.moe && m.mb <= 20000));
    const best = quick.reduce((a, m) => (!a || m.mb >= a.mb ? m : a), null);
    result.replaceChildren();
    if (!best) { result.append(el('p', 'fit-none', t('fit.none'))); return; }
    result.append(card(best, true));
    const others = good.filter((m) => m !== best).slice(-3).reverse();
    if (others.length) {
      const box = el('div', 'fit-others');
      box.append(el('small', '', t('fit.others')), ...others.map((m) => card(m)));
      result.append(box);
    }
  }
  fit.addEventListener('submit', (e) => e.preventDefault());
  range.addEventListener('input', pick);
  const kinds = Array.from(fit.querySelectorAll('[data-kind]'));
  const setKind = (b) => {
    kind = b.dataset.kind;
    kinds.forEach((x) => { x.classList.toggle('is-active', x === b); x.setAttribute('aria-checked', x === b); x.tabIndex = x === b ? 0 : -1; });
    pick();
  };
  kinds.forEach((b, i) => {
    b.tabIndex = i ? -1 : 0;
    b.addEventListener('click', () => setKind(b));
    b.addEventListener('keydown', (e) => {
      if (!/^Arrow/.test(e.key)) return;
      e.preventDefault();
      const next = kinds[1 - i];
      setKind(next); next.focus();
    });
  });

  /* ---------- The colours of the app, on the whole site (js/palette.js) ---------- */
  const box = document.getElementById('pick');
  function colours() {
    const P = window.PicoAccent;
    if (!P) return;
    const now = P.current();
    const dots = el('div', 'pick-dots');
    P.hues.forEach((h) => {
      const b = el('button', 'pick-dot' + (now.hue === h ? ' is-active' : ''));
      b.type = 'button';
      b.style.setProperty('--c', P.swatch(h));
      b.setAttribute('aria-label', P.label() + ' ' + h);
      b.setAttribute('aria-pressed', now.hue === h);
      b.addEventListener('click', () => P.pick(h));
      dots.append(b);
    });
    const styles = el('div', 'color-modes');
    P.styles.forEach((s) => {
      const b = el('button', 'md-ripple' + (now.style === s ? ' is-active' : ''), P.styleName(s));
      b.type = 'button';
      b.setAttribute('aria-pressed', now.style === s);
      b.addEventListener('click', () => P.pickStyle(s));
      styles.append(b);
    });
    box.replaceChildren(dots, styles);
  }
  document.addEventListener('accentchange', colours);

  /* ---------- Before the first version, the last block says so ---------- */
  ghData.get().then((d) => {
    if (d.releases.some((r) => !r.draft)) return;
    const p = document.getElementById('end-text');
    p.setAttribute('data-i18n', 'end.soon');
    p.textContent = t('end.soon');
  }).catch(() => {});

  const texts = () => { input.placeholder = t('ask.placeholder'); log.hidden = true; pick(); colours(); };
  onPage(texts);
  i18n.onChange(texts);
})();
