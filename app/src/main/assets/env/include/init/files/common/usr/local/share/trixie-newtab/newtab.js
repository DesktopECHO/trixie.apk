// A URL typed in the box opens as one; anything else is a search.
document.getElementById("search").addEventListener("submit", function (event) {
  var text = document.getElementById("q").value.trim();
  if (!text) { event.preventDefault(); return; }
  if (/^[a-z][a-z0-9+.-]*:\/\//i.test(text) || /^[^\s\/]+\.[a-z]{2,}(\/\S*)?$/i.test(text)) {
    event.preventDefault();
    location.href = /^[a-z][a-z0-9+.-]*:\/\//i.test(text) ? text : "https://" + text;
  }
});

// The links at the bottom: a new tab, and Chromium's own pages, which a link
// alone may not open.
document.querySelectorAll("nav a").forEach(function (link) {
  link.addEventListener("click", function (event) {
    event.preventDefault();
    var url = link.dataset.open;
    if (url) chrome.tabs.update({ url: url });
    else chrome.tabs.create({});
  });
});
