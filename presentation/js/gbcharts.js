/* GBCharts — graphiques Game Boy en SVG, zero dependance.
   Lib commune : le deck de presentation et les pages admin du collecteur
   peuvent la charger telle quelle. Aucune couleur en dur : tout passe par
   les variables CSS du theme, changer de palette re-skinne les graphiques
   sans les redessiner. */
var GBCharts = (function () {
  "use strict";
  var NS = "http://www.w3.org/2000/svg";

  function el(tag, attrs, text) {
    var node = document.createElementNS(NS, tag);
    for (var key in attrs) { node.setAttribute(key, attrs[key]); }
    if (text != null) { node.textContent = text; }
    return node;
  }

  function widthOf(container, fallback) {
    var w = container.clientWidth;
    return w > 0 ? w : fallback;
  }

  /* Histogramme a barres verticales.
     opts: { values: [n], height, format(v,i), labelEvery, showAxis } */
  function histogram(container, opts) {
    opts = opts || {};
    var values = opts.values || [];
    var height = opts.height || 110;
    var width = widthOf(container, 320);
    var max = Math.max.apply(null, values.concat([1]));
    var pad = { l: 2, r: 2, t: 6, b: 16 };
    var innerW = width - pad.l - pad.r;
    var innerH = height - pad.t - pad.b;
    var n = values.length;
    var gap = n > 1 ? Math.min(4, innerW / n * 0.25) : 0;
    var barW = (innerW - gap * (n - 1)) / n;

    var svg = el("svg", { viewBox: "0 0 " + width + " " + height,
                          width: "100%", role: "img" });
    values.forEach(function (v, i) {
      var barH = Math.round(innerH * v / max);
      var x = pad.l + i * (barW + gap);
      svg.appendChild(el("rect", {
        x: x, y: pad.t + innerH - barH,
        width: Math.max(1, barW), height: Math.max(1, barH),
        rx: 2, style: "fill:var(--dmg)"
      }));
      if (opts.labelEvery && i % opts.labelEvery === 0 && n > 1) {
        svg.appendChild(el("text", {
          x: x + barW / 2, y: height - 3, "text-anchor": "middle",
          "font-size": 10, style: "fill:var(--hint)"
        }, opts.format ? opts.format(v, i) : i));
      }
    });
    svg.appendChild(el("line", {
      x1: pad.l, y1: pad.t + innerH, x2: width - pad.r, y2: pad.t + innerH,
      "stroke-width": 1, style: "stroke:var(--line)"
    }));
    container.appendChild(svg);
    return svg;
  }

  /* Barres horizontales categorielles.
     opts: { items: [{label, value, color, note}], max, format(v), barH } */
  function hbars(container, opts) {
    opts = opts || {};
    var items = opts.items || [];
    if (!items.length) { return; }
    var max = opts.max || Math.max.apply(null, items.map(function (d) { return d.value; }));
    var rowH = opts.barH || 26;
    var width = widthOf(container, 320);
    var labelW = Math.min(140, width * 0.34);
    var svg = el("svg", { viewBox: "0 0 " + width + " " + items.length * rowH,
                          width: "100%", role: "img" });
    items.forEach(function (d, i) {
      var y = i * rowH;
      var barMax = width - labelW - 8;
      var barW = Math.max(2, barMax * d.value / max);
      svg.appendChild(el("text", {
        x: 0, y: y + rowH / 2 + 4, "font-size": 12,
        style: "fill:var(--text)"
      }, d.label));
      svg.appendChild(el("rect", {
        x: labelW, y: y + rowH / 2 - 8, width: barW, height: 16,
        rx: 3, style: "fill:" + (d.color || "var(--dmg)")
      }));
      svg.appendChild(el("text", {
        x: labelW + barW + 6, y: y + rowH / 2 + 4, "font-size": 12,
        style: "fill:var(--gb-light)"
      }, (opts.format ? opts.format(d.value) : d.value) + (d.note ? "  " + d.note : "")));
    });
    container.appendChild(svg);
    return svg;
  }

  /* Sparkline (activite dans le temps).
     opts: { values: [n], height, from, to } */
  function sparkline(container, opts) {
    opts = opts || {};
    var values = opts.values || [];
    var height = opts.height || 80;
    var width = widthOf(container, 320);
    var max = Math.max.apply(null, values.concat([1]));
    var pad = { t: 4, b: 14 };
    var innerH = height - pad.t - pad.b;
    var points = values.map(function (v, i) {
      var x = width * i / Math.max(1, values.length - 1);
      var y = pad.t + innerH - Math.round(innerH * v / max);
      return x.toFixed(1) + "," + y;
    });
    var svg = el("svg", { viewBox: "0 0 " + width + " " + height,
                          width: "100%", role: "img" });
    svg.appendChild(el("polyline", {
      fill: "none", "stroke-width": 2, style: "stroke:var(--dmg)",
      points: points.join(" ")
    }));
    svg.appendChild(el("text", {
      x: 0, y: height - 2, "font-size": 10, style: "fill:var(--hint)"
    }, opts.from || ""));
    svg.appendChild(el("text", {
      x: width, y: height - 2, "font-size": 10, "text-anchor": "end",
      style: "fill:var(--hint)"
    }, opts.to || "now"));
    container.appendChild(svg);
    return svg;
  }

  /* Grille de pastilles 4 tons (usage des palettes).
     opts: { items: [{name, count, colors: [c0,c1,c2,c3]}], max } */
  function palbars(container, opts) {
    opts = opts || {};
    var items = opts.items || [];
    if (!items.length) { return; }
    var max = opts.max || Math.max.apply(null, items.map(function (d) { return d.count; }));
    items.forEach(function (d) {
      var row = document.createElement("div");
      row.className = "gbc-palrow";
      var sw = document.createElement("span");
      sw.className = "gbc-sw";
      (d.colors || ["#555", "#777", "#aaa", "#ddd"]).forEach(function (c) {
        var i = document.createElement("i");
        i.style.background = c;
        sw.appendChild(i);
      });
      var bar = document.createElement("span");
      bar.className = "gbc-pbar";
      var fill = document.createElement("b");
      fill.style.width = Math.max(3, 100 * d.count / max) + "%";
      bar.appendChild(fill);
      var lab = document.createElement("span");
      lab.className = "gbc-plab";
      lab.textContent = d.name + "  ×" + d.count;
      row.appendChild(sw); row.appendChild(bar); row.appendChild(lab);
      container.appendChild(row);
    });
  }

  return { histogram: histogram, hbars: hbars, sparkline: sparkline, palbars: palbars };
})();
