// Runs in the isolated content-script world: the website cannot reach these variables.
(() => {
  const playing = new Set(); // media elements that have started with sound
  const audible = m => !m.paused && !m.ended && !m.muted;
  const names = ["hidden", "visibilityState"];
  let active = false;

  const anyAudible = () => [...playing].some(audible);

  function enable() {
    if (active) return;
    const pageDocument = window.wrappedJSObject.document;
    for (const name of names) {
      const fake = name === "hidden" ? false : "visible";
      Object.defineProperty(pageDocument, name, {
        configurable: true,
        // document[name] read from here is always the browser's real value
        get: exportFunction(() => anyAudible() ? fake : document[name], window)
      });
    }
    active = true;
  }

  function disable() {
    if (!active) return;
    for (const name of names) delete window.wrappedJSObject.document[name];
    active = false;
  }

  const events = ["pause", "ended", "emptied", "volumechange"];

  function update(event) {
    const media = event.target;
    if (!(media instanceof HTMLMediaElement)) return;
    if (audible(media)) {
      if (!playing.has(media)) {
        playing.add(media);
        // listen on the element too: it may be removed from the page later
        for (const type of events) media.addEventListener(type, update);
      }
      enable();
    } else if (playing.delete(media)) {
      for (const type of events) media.removeEventListener(type, update);
      if (!anyAudible()) disable(); // other media may still be playing
    }
  }

  document.addEventListener("playing", update, true);
  document.addEventListener("volumechange", update, true);

  // Registered first, so it runs before the site's own listeners.
  // It lets the event through unless something audible is playing.
  window.addEventListener("visibilitychange", e => {
    if (anyAudible()) e.stopImmediatePropagation();
  }, true);
})();
