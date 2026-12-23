// PicoChat's face, drawn live on every page: it blinks, its eyes follow the pointer, and it has moods
// (class is-thinking, is-happy or is-sad on the block around it). Still when the system asks for less motion.
(function () {
  const faces = Array.from(document.querySelectorAll('.big-face .face, .brand .face'));
  const still = matchMedia('(prefers-reduced-motion: reduce)');

  function blink() {
    if (!still.matches && !document.hidden) {
      faces.forEach((f) => {
        f.classList.add('is-blinking');
        setTimeout(() => f.classList.remove('is-blinking'), 140);
      });
    }
    setTimeout(blink, 2600 + Math.random() * 3800);
  }
  setTimeout(blink, 1800);

  if (matchMedia('(hover: hover) and (pointer: fine)').matches) {
    let x = 0, y = 0, queued = false;
    const look = () => {
      queued = false;
      if (still.matches) return;
      faces.forEach((f) => {
        const r = f.getBoundingClientRect();
        if (r.bottom < 0 || r.top > innerHeight) return;
        const dx = x - (r.left + r.width / 2), dy = y - (r.top + r.height / 2);
        const far = Math.hypot(dx, dy) || 1, pull = Math.min(1, far / 260);
        f.style.setProperty('--look-x', (dx / far) * pull * 46 + 'px'); // units of the drawing, not of the screen
        f.style.setProperty('--look-y', (dy / far) * pull * 34 + 'px');
      });
    };
    addEventListener('pointermove', (e) => {
      x = e.clientX; y = e.clientY;
      if (!queued) { queued = true; requestAnimationFrame(look); }
    }, { passive: true });
  }

  window.PicoFace = {
    mood(name) {
      document.querySelectorAll('.big-face').forEach((b) => {
        b.classList.remove('is-thinking', 'is-happy', 'is-sad');
        if (name) b.classList.add('is-' + name);
      });
    },
  };
})();
