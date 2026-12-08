/* Scheme Settle — the local interface.
 *
 * Every rule and every sum lives in the Java domain behind /api; this file only
 * draws the answers. All user text goes in with textContent, never as markup. */
(function () {
  "use strict";

  var meta = null;    // /api/state
  var scheme = null;  // the open scheme view
  var editingScheme = null; // id of the scheme whose terms are in the form, or null for new
  var editingNote = null;   // id of the credit note in the form, or null for new

  function el(tag, cls, text) {
    var n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text !== undefined && text !== null) n.textContent = String(text);
    return n;
  }
  function byId(id) { return document.getElementById(id); }
  function clear(n) { while (n.firstChild) n.removeChild(n.firstChild); }
  function row(cells, header, numeric) {
    var tr = el("tr");
    cells.forEach(function (c, i) {
      var td = el(header ? "th" : "td");
      if (numeric && numeric.indexOf(i) >= 0) td.className = "num";
      if (c instanceof Node) td.appendChild(c); else td.textContent = c == null ? "" : String(c);
      tr.appendChild(td);
    });
    return tr;
  }
  function chip(text, colour) { return el("span", "chip " + colour, text); }
  function button(text, onClick) { var b = el("button", "", text); b.type = "button"; b.addEventListener("click", onClick); return b; }
  function input(value, label, mode) {
    var i = el("input"); i.type = "text"; i.value = value || ""; i.setAttribute("aria-label", label);
    if (mode) i.inputMode = mode;
    return i;
  }
  function select(options, value, label) {
    var s = el("select"); s.setAttribute("aria-label", label);
    options.forEach(function (o) { var op = el("option", "", o[1]); op.value = o[0]; s.appendChild(op); });
    if (value) s.value = value;
    return s;
  }

  function flash(msg, level) {
    var box = byId("flash");
    box.textContent = msg || "";
    if (level) box.setAttribute("data-level", level); else box.removeAttribute("data-level");
    box.hidden = !msg;
  }

  function api(method, path, body) {
    var opts = { method: method, headers: {} };
    if (body !== undefined) { opts.headers["Content-Type"] = "application/json"; opts.body = JSON.stringify(body); }
    return fetch(path, opts).then(function (r) {
      return r.json().then(function (j) {
        if (!r.ok) throw new Error(j && j.error ? j.error : "the tool returned " + r.status);
        return j;
      });
    });
  }
  function fail(e) { flash(e.message, "bad"); }
  function q(params) {
    return "?" + Object.keys(params).map(function (k) { return encodeURIComponent(k) + "=" + encodeURIComponent(params[k]); }).join("&");
  }

  var STATUS_COLOUR = { ACCRUING: "grey", NOTHING_EARNED: "grey", TO_LODGE: "amber", AWAITING: "amber",
    SHORT: "red", SETTLED: "green", OVER: "amber", CLOSED: "grey" };

  /* ---------- state: totals, scheme list, sales, notes ---------- */

  function loadState() {
    return api("GET", "/api/state").then(function (s) {
      meta = s;
      byId("data-file").textContent = s.dataFile;
      ["s-date", "l-date", "n-date"].forEach(function (id) { if (!byId(id).value) byId(id).value = s.today; });
      drawTotals(); drawSchemes(); drawSales(); drawNotes(); drawSettings();
      if (!byId("allocs").rows.length) resetNoteForm(); else refreshAllocOptions();
    });
  }

  function drawTotals() {
    var t = meta.totals, box = byId("totals");
    clear(box);
    [["Accrued", t.accrued, ""], ["Lodged", t.lodged, ""], ["Settled", t.settled, ""],
     ["Earned, not lodged", t.unlodged, t.unlodged.replace(/[^1-9]/g, "") ? "warn" : ""],
     ["Claimed, not paid", t.shortfall, t.shortfall.replace(/[^1-9]/g, "") ? "bad" : ""],
     ["Credit notes unallocated", t.unallocated, t.unallocated.replace(/[^1-9]/g, "") ? "warn" : ""]].forEach(function (s) {
      var d = el("div", "stat " + s[2]);
      d.appendChild(el("div", "k", s[0]));
      d.appendChild(el("div", "v", s[1]));
      box.appendChild(d);
    });
  }

  function drawSchemes() {
    var t = byId("schemes");
    clear(t);
    if (!meta.schemes.length) {
      t.appendChild(row(["No schemes yet. Add one from the company's circular."]));
      return;
    }
    t.appendChild(row(["Company", "Scheme", "Valid", "Claim by", "Accrued", "Lodged", "Settled", "Status", "Issues", ""], true, [4, 5, 6]));
    meta.schemes.forEach(function (s) {
      var issues = s.bad ? chip(s.bad + " to fix", "red") : s.warn ? chip(s.warn + " to check", "amber") : "";
      var tr = row([s.company, s.name + (s.circular ? " · " + s.circular : ""), s.from + " – " + s.to, s.claimBy || "—",
        s.accrued, s.lodged, s.settled, chip(s.statusLabel, STATUS_COLOUR[s.status]), issues,
        button("Open", function () { openScheme(s.id); })], false, [4, 5, 6]);
      if (scheme && scheme.id === s.id) tr.className = "sel";
      t.appendChild(tr);
    });
  }

  /* ---------- scheme form ---------- */

  var PAYOUTS = [["PERCENT", "% of value"], ["PER_UNIT", "per unit"], ["FLAT", "flat amount"]];

  function addSlabRow(s) {
    var t = byId("slabs");
    if (!t.rows.length) t.appendChild(row(["Reaching", "Pays", "Rate or amount", ""], true));
    var tr = el("tr");
    var from = input(s && s.from, "Slab threshold", "decimal");
    var payout = select(PAYOUTS, s && s.payout, "Slab payout");
    var rate = input(s && s.rate, "Slab rate or amount", "decimal");
    [from, payout, rate, button("Remove", function () { tr.remove(); })].forEach(function (n) {
      var td = el("td"); td.appendChild(n); tr.appendChild(td);
    });
    t.appendChild(tr);
  }

  function slabRows() {
    var out = [];
    Array.prototype.slice.call(byId("slabs").rows, 1).forEach(function (tr) {
      var f = tr.querySelectorAll("input, select");
      out.push({ from: f[0].value, payout: f[1].value, rate: f[2].value });
    });
    return out;
  }

  var TERM_FIELDS = ["company", "circular", "name", "from", "to", "claimBy", "skus", "mechanic", "scope", "cap", "basis",
    "buyQty", "freeQty", "freeUnitValue", "notes"];

  function showSchemeForm(v) {
    editingScheme = v ? v.id : null;
    byId("scheme-form-panel").hidden = false;
    byId("scheme-form-title").textContent = v ? "Edit scheme " + v.id + " — " + v.name : "New scheme";
    byId("delete-scheme").hidden = !v;
    var t = v ? v.terms : { mechanic: "SLAB", scope: "INVOICE", basis: "VALUE" };
    TERM_FIELDS.forEach(function (f) { byId("f-" + f).value = t[f] || ""; });
    clear(byId("slabs"));
    (t.slabs && t.slabs.length ? t.slabs : [null]).forEach(addSlabRow);
    toggleMechanic();
    byId("f-company").focus();
  }

  function toggleMechanic() {
    var bx = byId("f-mechanic").value === "BUY_X_GET_Y";
    byId("slab-block").hidden = bx;
    byId("bxgy-block").hidden = !bx;
  }

  byId("f-mechanic").addEventListener("change", toggleMechanic);
  byId("add-slab").addEventListener("click", function () { addSlabRow(null); });
  byId("new-scheme").addEventListener("click", function () { showSchemeForm(null); });
  byId("cancel-scheme").addEventListener("click", function () { byId("scheme-form-panel").hidden = true; });
  byId("edit-scheme").addEventListener("click", function () { showSchemeForm(scheme); });

  byId("scheme-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    var b = {};
    TERM_FIELDS.forEach(function (f) { b[f] = byId("f-" + f).value; });
    b.slabs = slabRows();
    var req = editingScheme ? api("PUT", "/api/scheme" + q({ id: editingScheme }), b) : api("POST", "/api/scheme", b);
    req.then(function (v) {
      byId("scheme-form-panel").hidden = true;
      flash("Scheme " + v.id + " saved.", "ok");
      show(v);
      return loadState();
    }).catch(fail);
  });

  byId("delete-scheme").addEventListener("click", function () {
    if (!editingScheme || !window.confirm("Delete scheme " + editingScheme + "?")) return;
    api("DELETE", "/api/scheme" + q({ id: editingScheme })).then(function () {
      byId("scheme-form-panel").hidden = true; byId("scheme-panel").hidden = true;
      scheme = null;
      flash("Scheme deleted.", "ok");
      return loadState();
    }).catch(fail);
  });

  /* ---------- one scheme ---------- */

  function openScheme(id) {
    api("GET", "/api/scheme" + q({ id: id })).then(function (v) { flash(""); show(v); drawSchemes(); }).catch(fail);
  }

  function update(promise, message) {
    return promise.then(function (v) { flash(message, "ok"); show(v); return loadState(); }).catch(fail);
  }

  function show(v) {
    scheme = v;
    byId("scheme-panel").hidden = false;
    var box = byId("verdict");
    clear(box);
    box.className = "result-primary " + (v.bad ? "verdict-bad" : v.status === "SETTLED" ? "verdict-ok" : "");
    box.appendChild(el("div", "k", v.id + " · " + v.company + " · " + v.name + (v.circular ? " · circular " + v.circular : "") +
      " · " + v.from + " to " + v.to + (v.claimBy ? " · claim by " + v.claimBy : "")));
    box.appendChild(el("div", "v", v.statusLabel + " — accrued " + v.accrued));
    box.appendChild(el("div", "sub", "Lodged " + v.lodged + " · settled " + v.settled + " · earned not lodged " + v.unlodged +
      " · claimed not paid " + v.shortfall + (v.capped ? " · capped (gross " + v.gross + ")" : "") +
      (v.closed ? " · closed: " + v.closeNote : "")));

    var ul = byId("findings");
    clear(ul);
    v.findings.forEach(function (f) {
      var li = el("li", f.level === "BAD" ? "bad" : "warn");
      li.appendChild(el("strong", "", f.level === "BAD" ? "act" : "check"));
      li.appendChild(document.createTextNode(f.message));
      ul.appendChild(li);
    });
    ul.hidden = !v.findings.length;

    byId("terms-text").textContent = v.termsText;
    var t = byId("lines");
    clear(t);
    if (!v.lines.length) {
      t.appendChild(row(["No eligible sales posted in the scheme period yet."]));
    } else {
      var first = v.scope === "INVOICE" ? "Invoice · retailer" : v.scope === "RETAILER" ? "Retailer" : "Group";
      t.appendChild(row([first, "Date", "Net units", "Net value", "Earned", "Claim", "Headroom"], true, [2, 3, 5]));
      v.lines.forEach(function (l) {
        t.appendChild(row([l.label, l.date, l.units, l.value, l.earned, l.amount, l.toNext], false, [2, 3, 5]));
      });
    }

    var lt = byId("lodgements");
    clear(lt);
    if (!v.lodgements.length) {
      lt.appendChild(row(["Nothing lodged yet."]));
    } else {
      lt.appendChild(row(["Claim", "Lodged on", "Amount", "Note", ""], true, [2]));
      v.lodgements.forEach(function (l) {
        lt.appendChild(row([l.claimNo, l.date, l.amount, l.note, button("Remove", function () {
          if (!window.confirm("Remove claim " + l.claimNo + " from this scheme?")) return;
          update(api("DELETE", "/api/lodge" + q({ id: v.id, claim: l.claimNo })), "Claim " + l.claimNo + " removed.");
        })], false, [2]));
      });
    }
    byId("l-amount").placeholder = v.openToLodge ? v.openToLodge : "nothing open";
    byId("lodge-save").disabled = v.closed;

    var st = byId("settlements");
    clear(st);
    if (!v.settlements.length) {
      st.appendChild(row(["No credit note allocated to this scheme yet."]));
    } else {
      st.appendChild(row(["Credit note", "Date", "Allocated"], true, [2]));
      v.settlements.forEach(function (s) { st.appendChild(row([s.number, s.date, s.amount], false, [2])); });
    }

    byId("open-sheet").href = "/api/claim.html" + q({ id: v.id });
    byId("csv-sheet").href = "/api/claim.csv" + q({ id: v.id });
    byId("c-label").textContent = v.closed ? "Closed: " + v.closeNote : "Close the scheme";
    byId("c-note").hidden = v.closed;
    byId("close-btn").textContent = v.closed ? "Reopen scheme" : "Close scheme";
  }

  byId("lodge-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    var b = { claimNo: byId("l-claimNo").value, date: byId("l-date").value, amount: byId("l-amount").value, note: byId("l-note").value };
    update(api("POST", "/api/lodge" + q({ id: scheme.id }), b), "Claim " + b.claimNo + " recorded.").then(function () {
      if (byId("flash").getAttribute("data-level") === "ok") { byId("l-claimNo").value = ""; byId("l-amount").value = ""; byId("l-note").value = ""; }
    });
  });

  byId("close-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    if (scheme.closed) {
      update(api("POST", "/api/reopen" + q({ id: scheme.id })), "Scheme reopened.");
    } else {
      update(api("POST", "/api/close" + q({ id: scheme.id }), { note: byId("c-note").value }), "Scheme closed.")
        .then(function () { byId("c-note").value = ""; });
    }
  });

  /* ---------- sales ---------- */

  function addSaleLine() {
    var t = byId("sale-lines");
    if (!t.rows.length) t.appendChild(row(["SKU", "Quantity", "Taxable value", ""], true));
    var tr = el("tr");
    [input("", "SKU"), input("", "Quantity", "numeric"), input("", "Taxable value", "decimal"),
     button("Remove", function () { tr.remove(); })].forEach(function (n) { var td = el("td"); td.appendChild(n); tr.appendChild(td); });
    t.appendChild(tr);
  }

  function resetSaleForm() {
    clear(byId("sale-lines"));
    addSaleLine(); addSaleLine();
    ["s-invoiceNo", "s-retailer", "s-returnOf"].forEach(function (id) { byId(id).value = ""; });
  }

  byId("add-line").addEventListener("click", addSaleLine);

  // Refresh the open scheme too: a posted sale changes its accrual.
  function afterSales(message) {
    flash(message, "ok");
    var p = loadState();
    if (scheme) p = p.then(function () { return api("GET", "/api/scheme" + q({ id: scheme.id })).then(show); });
    return p;
  }

  byId("sale-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    var lines = [];
    Array.prototype.slice.call(byId("sale-lines").rows, 1).forEach(function (tr) {
      var f = tr.querySelectorAll("input");
      lines.push({ sku: f[0].value, qty: f[1].value, value: f[2].value });
    });
    var b = { invoiceNo: byId("s-invoiceNo").value, date: byId("s-date").value, retailer: byId("s-retailer").value,
      returnOf: byId("s-returnOf").value, lines: lines };
    api("POST", "/api/sale", b).then(function () {
      resetSaleForm();
      return afterSales((b.returnOf ? "Return " : "Invoice ") + b.invoiceNo + " posted.");
    }).catch(fail);
  });

  byId("csv-file").addEventListener("change", function () {
    var f = byId("csv-file").files[0];
    if (!f) return;
    f.text().then(function (txt) { byId("csv-text").value = txt; }).catch(fail);
  });

  byId("csv-import").addEventListener("click", function () {
    api("POST", "/api/sales-csv", { csv: byId("csv-text").value }).then(function (r) {
      byId("csv-text").value = ""; byId("csv-file").value = "";
      return afterSales(r.posted + " invoice" + (r.posted === 1 ? "" : "s") + " imported.");
    }).catch(fail);
  });

  function drawSales() {
    var t = byId("sales");
    clear(t);
    byId("sales-count").textContent = meta.salesCount + " invoice" + (meta.salesCount === 1 ? "" : "s") + " posted" +
      (meta.salesCount > meta.sales.length ? "; the latest " + meta.sales.length + " are shown." : ".");
    if (!meta.sales.length) return;
    t.appendChild(row(["Invoice", "Date", "Retailer", "SKUs", "Units", "Taxable value", ""], true, [4, 5]));
    meta.sales.forEach(function (s) {
      t.appendChild(row([s.invoiceNo + (s.returnOf ? " (return of " + s.returnOf + ")" : ""), s.date, s.retailer,
        s.skus.join(", "), s.units, s.value, button("Delete", function () {
          if (!window.confirm("Delete " + s.invoiceNo + "? Accruals will be recomputed without it.")) return;
          api("DELETE", "/api/sale" + q({ invoice: s.invoiceNo })).then(function () { return afterSales(s.invoiceNo + " deleted."); }).catch(fail);
        })], false, [4, 5]));
    });
  }

  /* ---------- credit notes ---------- */

  function schemeOptions() {
    return [["", "— scheme —"]].concat(meta.schemes.map(function (s) { return [s.id, s.id + " · " + s.company + " · " + s.name]; }));
  }

  // Schemes added after the form was drawn must appear in its drop-downs.
  function refreshAllocOptions() {
    byId("allocs").querySelectorAll("select").forEach(function (sel) {
      var keep = sel.value;
      clear(sel);
      schemeOptions().forEach(function (o) { var op = el("option", "", o[1]); op.value = o[0]; sel.appendChild(op); });
      sel.value = keep;
    });
  }

  function addAlloc(a) {
    var t = byId("allocs");
    if (!t.rows.length) t.appendChild(row(["Settles scheme", "Amount", ""], true));
    var tr = el("tr");
    [select(schemeOptions(), a && a.schemeId, "Scheme settled"), input(a && a.amount, "Amount allocated", "decimal"),
     button("Remove", function () { tr.remove(); })].forEach(function (n) { var td = el("td"); td.appendChild(n); tr.appendChild(td); });
    t.appendChild(tr);
  }

  var NOTE_FIELDS = ["company", "number", "date", "kind", "taxable", "tax", "note"];

  function resetNoteForm(n) {
    editingNote = n ? n.id : null;
    byId("note-form-title").textContent = n ? "Edit credit note " + n.number : "New credit note";
    byId("cancel-note").hidden = !n;
    NOTE_FIELDS.forEach(function (f) { byId("n-" + f).value = n ? n[f] : f === "kind" ? "FINANCIAL" : f === "date" ? meta.today : ""; });
    clear(byId("allocs"));
    (n && n.allocations.length ? n.allocations : [null]).forEach(addAlloc);
  }

  byId("add-alloc").addEventListener("click", function () { addAlloc(null); });
  byId("cancel-note").addEventListener("click", function () { resetNoteForm(null); });

  byId("note-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    var b = {};
    NOTE_FIELDS.forEach(function (f) { b[f] = byId("n-" + f).value; });
    b.allocations = [];
    Array.prototype.slice.call(byId("allocs").rows, 1).forEach(function (tr) {
      var f = tr.querySelectorAll("input, select");
      b.allocations.push({ schemeId: f[0].value, amount: f[1].value });
    });
    var req = editingNote ? api("PUT", "/api/note" + q({ id: editingNote }), b) : api("POST", "/api/note", b);
    req.then(function () {
      resetNoteForm(null);
      return afterSales("Credit note " + b.number + " saved.");
    }).catch(fail);
  });

  function drawNotes() {
    var t = byId("notes");
    clear(t);
    if (!meta.notes.length) { t.appendChild(row(["No credit notes recorded yet."])); return; }
    t.appendChild(row(["Company", "Number", "Date", "Kind", "Before tax", "Tax", "Allocated to", "Unallocated", ""], true, [4, 5, 7]));
    meta.notes.forEach(function (n) {
      var acts = el("span");
      acts.appendChild(button("Edit", function () { resetNoteForm(n); byId("n-company").focus(); }));
      acts.appendChild(document.createTextNode(" "));
      acts.appendChild(button("Delete", function () {
        if (!window.confirm("Delete credit note " + n.number + "?")) return;
        api("DELETE", "/api/note" + q({ id: n.id })).then(function () { return afterSales("Credit note deleted."); }).catch(fail);
      }));
      var un = n.unallocatedMinor > 0 ? chip(n.unallocated, "amber") : n.unallocated;
      t.appendChild(row([n.company, n.number, n.date, n.kind === "TAX" ? "Tax" : "Financial", n.taxableShown, n.taxShown,
        n.allocations.map(function (a) { return a.schemeId + " " + meta.symbol + a.amount; }).join(", ") || "—", un, acts],
        false, [4, 5, 7]));
    });
  }

  /* ---------- settings ---------- */

  function drawSettings() {
    var s = meta.settings;
    byId("g-currency").value = s.currency;
    byId("g-tolerance").value = s.tolerance;
    byId("g-warnDays").value = s.warnDays;
    byId("g-ageDays").value = s.ageDays;
  }

  byId("settings-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    var b = { currency: byId("g-currency").value, tolerance: byId("g-tolerance").value,
      warnDays: byId("g-warnDays").value, ageDays: byId("g-ageDays").value };
    api("PUT", "/api/settings", b).then(function () { return afterSales("Settings saved."); }).catch(fail);
  });

  resetSaleForm();
  loadState().catch(fail);
})();
