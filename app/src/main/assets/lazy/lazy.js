// Images and frames load when near the screen. Video and audio wait for Play.
(() => {
  // Only plain file media. Streaming players (blob:, or no source yet) are left alone.
  const hold = (media, src) => {
    if ((media.localName === "video" || media.localName === "audio") &&
        src && !src.startsWith("blob:") && !media.autoplay) media.preload = "none";
  };
  const tune = el => {
    const tag = el.localName;
    if (tag === "img" || tag === "iframe") {
      if (!el.hasAttribute("loading") && el.getAttribute("fetchpriority") !== "high") el.loading = "lazy";
    } else if (tag === "video" || tag === "audio") {
      hold(el, el.getAttribute("src"));
    } else if (tag === "source" && el.parentElement) {
      hold(el.parentElement, el.getAttribute("src"));
    }
  };
  const scan = node => {
    if (node.nodeType !== 1) return;
    tune(node);
    if (node.firstElementChild) node.querySelectorAll("img,iframe,video,audio,source").forEach(tune);
  };
  new MutationObserver(list => list.forEach(m => m.addedNodes.forEach(scan)))
    .observe(document, { childList: true, subtree: true });
  if (document.documentElement) scan(document.documentElement);
})();
