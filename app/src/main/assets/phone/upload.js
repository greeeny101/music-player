"use strict";
/**
 * Upload songs (phase 7): the card on the phone page that copies songs from this phone to the tablet.
 * Pick a folder or songs → their names and lengths are read here (tags.js) → the tablet says which it needs → staff
 * choose → only those are sent, one at a time, so a pause (another app opened, the phone asleep) costs at most one song.
 *
 * Uses the page's own helpers ($, el, api, failed, banner, code, uploadNote). Everything from a file is shown as text, never HTML.
 */
(() => {
  const box = $("upload");
  const PLAYS = ["mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav"];
  const CANNOT_PLAY = ["wma", "m4p", "aif", "aiff", "ape", "wv", "mpc", "dsf", "dff", "amr", "mka", "mid"];
  const MAX_SONGS = 5000;
  const READ_AT_ONCE = 4;
  const FIRST_GUESS = 2.5e6;       // bytes a second over the bar's Wi-Fi, until one has been measured
  const TOO_QUIET_MS = 30000;      // a song that stops moving for this long is sent again

  let songs = [];                  // the songs picked, in order: { file, path, title, artist, id, seconds }
  let isFolder = false;
  let folder = null;               // the picked folder's name, when the browser says it
  let leftOut = null;              // "2 files left out: the tablet can't play .wma"
  let plan = null;                 // the tablet's answer: { token, songs, unfinished, room, playlists }
  let ticked = new Set();
  let choice = { where: "library" };
  let job = null;                  // while sending
  let calledOff = false;           // staff tapped Cancel while the browser was still getting the folder ready
  let run = 0;                     // goes up when staff cancel or start again, so older work stops

  // ------------------------------------------------------------ small helpers

  const show = (...parts) => {
    uploadNote(null); // sending and unfinished say so on Basic themselves
    box.replaceChildren(...parts.flat().filter(Boolean));
  };
  const button = (text, onclick, kind) => el("button", Object.assign({ type: "button", onclick }, kind ? { class: kind } : {}), text);
  const row = (...buttons) => el("div", { class: "row" }, ...buttons);
  const wide = (text, onclick, kind) => button(text, onclick, ("wide " + (kind || "")).trim());
  const heading = (text, kind) => el("div", { class: "upHeading" + (kind ? " " + kind : "") }, text);
  const hint = (text) => el("div", { class: "hint" }, text);
  const others = (n) => n === 1 ? "other one" : "other " + n.toLocaleString("en-GB");
  const quoted = (name) => "\u201C" + name + "\u201D";
  const count = (n) => n === 1 ? "1 song" : n.toLocaleString("en-GB") + " songs";
  const number = (n, kind, text, more) => el("div", { class: "upNumber" }, el("span", { class: "n " + kind }, n.toLocaleString("en-GB")),
    el("div", {}, el("div", {}, text), more ? el("div", { class: "sub" }, more) : null));

  /** Something is going on: a turning ring, so it doesn't look stuck. */
  const busy = (text) => el("div", { class: "upHeading upBusy", role: "status" }, el("span", { class: "upRing", "aria-hidden": "true" }), el("span", {}, text));

  /** Until the screen has been drawn, so that what was just shown is seen before slow work starts. */
  const drawn = () => new Promise((resolve) => {
    const timer = setTimeout(resolve, 300); // nothing is drawn while the page is behind another app
    requestAnimationFrame(() => setTimeout(() => { clearTimeout(timer); resolve(); }));
  });

  /** A bar in two parts: [a] of the first colour, [b] of the second. */
  function bar(a, b, kindA, kindB) {
    const part = (n, kind) => n > 0 ? el("div", { class: kind, style: "flex: " + n + " 1 0" }) : null;
    return el("div", { class: "upBar", "aria-hidden": "true" }, part(a, kindA), part(b, kindB));
  }

  function size(bytes) {
    if (bytes >= 1e9) return (bytes / 1e9).toFixed(1) + " GB";
    return Math.max(1, Math.round(bytes / 1e6)) + " MB";
  }

  function howLong(seconds) {
    if (seconds < 55) return "less than a minute";
    const minutes = Math.round(seconds / 60);
    if (minutes < 90) return "about " + (minutes === 1 ? "1 minute" : minutes + " minutes");
    const hours = Math.round(minutes / 60);
    return "about " + (hours === 1 ? "1 hour" : hours + " hours");
  }

  // Kept on this phone: the speed measured last time, and an upload that isn't finished.
  function kept(name) { try { return JSON.parse(localStorage.getItem(name)); } catch (e) { return null; } }
  function keep(name, value) { try { if (value === null) localStorage.removeItem(name); else localStorage.setItem(name, JSON.stringify(value)); } catch (e) { /* private browsing */ } }
  const speed = () => kept("uploadSpeed") || FIRST_GUESS;

  /** Waits [ms], or until the page is back on the screen. */
  function pause(ms) {
    return new Promise((resolve) => {
      const back = () => { if (!document.hidden) done(); };
      const done = () => { clearTimeout(timer); document.removeEventListener("visibilitychange", back); resolve(); };
      const timer = setTimeout(done, ms);
      document.addEventListener("visibilitychange", back);
    });
  }

  const inPlan = (i) => plan.songs[i];
  const isHere = (i) => inPlan(i).kind === "here";
  const isRepeat = (i) => inPlan(i).kind === "repeat";
  const all = () => songs.map((s, i) => i);
  const toSend = () => all().filter((i) => ticked.has(i) && !isHere(i));
  const here = () => all().filter((i) => ticked.has(i) && isHere(i));
  const bytesOf = (list) => list.reduce((n, i) => n + songs[i].file.size, 0);

  // ------------------------------------------------------------ 1: the card

  function home(problem) {
    run++;
    songs = [];
    plan = null;
    job = null;
    const canPickFolder = "webkitdirectory" in $("uploadFolder");
    show(
      el("div", {}, "Copy songs from this phone to the tablet. Songs it already has aren\u2019t sent again."),
      problem ? el("div", { class: "problem" }, problem) : null,
      canPickFolder ? row(wide("Pick a folder", () => pick(true), "primary")) : null,
      canPickFolder ? hint("Makes a playlist with the folder\u2019s name.") : null,
      row(wide("Pick songs", () => pick(false), canPickFolder ? "" : "primary")),
      hint("For a few songs. They go in the Library, and in a playlist if you want."),
      hint("Songs in Spotify, Apple Music or Amazon Music can\u2019t be copied. Import the playlist above instead."),
    );
  }

  /**
   * After a big folder is picked, the browser takes a while to go through it before it tells this page anything. So the
   * buttons go at once, or it looks as if nothing happened and staff tap again (the user, 2026-12-30).
   */
  function pick(wholeFolder) {
    calledOff = false;
    (wholeFolder ? $("uploadFolder") : $("uploadSongs")).click();
    // Not every browser says when nothing was picked, so there's always a way back.
    const back = button("Cancel", () => { home(); calledOff = true; });
    back.disabled = true; // a double tap on Pick mustn't land on it
    setTimeout(() => { back.disabled = false; }, 1000);
    show(busy(wholeFolder ? "Getting the folder ready\u2026" : "Getting the songs ready\u2026"),
      hint(wholeFolder ? "A folder with a lot of songs can take a minute. Nothing is sent yet." : "Nothing is sent yet."), row(back));
  }

  for (const [input, wholeFolder] of [[$("uploadFolder"), true], [$("uploadSongs"), false]]) {
    input.addEventListener("change", () => {
      const files = [...input.files];
      input.value = "";
      if (calledOff) { calledOff = false; return; }
      picked(files, wholeFolder);
    });
    input.addEventListener("cancel", () => { if (!songs.length && !job) home(); });
  }

  // ------------------------------------------------------------ reading the songs, and asking the tablet

  const ending = (name) => name.includes(".") ? name.split(".").pop().toLowerCase() : "";
  const order = new Intl.Collator("en", { numeric: true, sensitivity: "base" });

  async function picked(files, wholeFolder) {
    const first = ++run;
    show(busy(files.length > 1 ? "Going through " + files.length.toLocaleString("en-GB") + " files\u2026" : "Going through the file\u2026"));
    await drawn();
    if (run !== first) return;
    isFolder = wholeFolder;
    // Not the "._" files a Mac leaves beside each song.
    const found = files.filter((f) => !f.name.startsWith(".")).map((file) => ({ file, path: file.webkitRelativePath || file.name }));
    songs = found.filter((s) => PLAYS.includes(ending(s.file.name)) && s.file.size > 0);
    folder = wholeFolder && found.length && found[0].path.includes("/") ? found[0].path.split("/")[0] : null;
    const cannot = found.filter((s) => CANNOT_PLAY.includes(ending(s.file.name)));
    leftOut = !cannot.length ? null : (cannot.length === 1 ? "1 file left out" : cannot.length + " files left out") + ": the tablet can\u2019t play " +
      [...new Set(cannot.map((s) => "." + ending(s.file.name)))].join(", ") + ".";
    if (!songs.length) {
      home(cannot.length ? "The tablet can\u2019t play those: " + leftOut
        : wholeFolder ? "No songs found in that folder. If they\u2019re in folders inside it, pick one of those instead."
        : "Those aren\u2019t songs the tablet can play (MP3, M4A, FLAC, Ogg or WAV).");
      return;
    }
    if (songs.length > MAX_SONGS) {
      home("That\u2019s " + count(songs.length) + ", more than can be sent in one go (" + count(MAX_SONGS) + "). Pick a smaller folder.");
      return;
    }
    if (wholeFolder) {
      // The folder's own songs first, then those in folders inside it, by name ("2 - …" before "10 - …").
      const place = (s) => { const at = s.path.lastIndexOf("/"); return [s.path.slice(0, at), s.path.slice(at + 1)]; };
      songs.sort((a, b) => { const [x, y] = [place(a), place(b)]; return order.compare(x[0], y[0]) || order.compare(x[1], y[1]); });
    }
    const mine = ++run;
    if (!(await readNames(mine)) || !(await check(mine))) return;
    ticked = new Set(all().filter((i) => !isRepeat(i) && !inPlan(i).off));
    choice = plan.unfinished ? carryingOn(plan.unfinished)
      : isFolder ? { where: "name", name: folder || "" }
      : { where: "library", name: "", id: plan.playlists.length ? plan.playlists[0].id : null };
    overview();
  }

  async function readNames(mine) {
    const text = heading("");
    const fill = el("div", {});
    show(text, fill, hint("Nothing is sent yet."), row(button("Cancel", () => home())));
    let next = 0;
    let done = 0;
    const say = () => {
      text.textContent = songs.length === 1 ? "Looking at the song\u2026" : "Looking at the songs: " + done + " of " + songs.length;
      fill.replaceChildren(bar(done, songs.length - done, "amber", "line"));
    };
    say();
    await Promise.all(Array.from({ length: READ_AT_ONCE }, async () => {
      while (next < songs.length && run === mine) {
        const song = songs[next++];
        try {
          Object.assign(song, await SongTags.read(song.file));
          if (!song.seconds) song.seconds = await secondsByPlayer(song.file);
        } catch (e) { /* the tablet is told what's known: its name and size */ }
        done++;
        if (run === mine) say();
      }
    }));
    return run === mine;
  }

  /** For the few files that don't say how long they are: the browser opens the song, without playing it. */
  function secondsByPlayer(file) {
    return new Promise((resolve) => {
      const player = new Audio();
      const address = URL.createObjectURL(file);
      const done = (seconds) => { clearTimeout(timer); player.removeAttribute("src"); URL.revokeObjectURL(address); resolve(seconds > 0 && Number.isFinite(seconds) ? Math.round(seconds) : null); };
      const timer = setTimeout(() => done(null), 5000);
      player.preload = "metadata";
      player.onloadedmetadata = () => done(player.duration);
      player.onerror = () => done(null);
      player.src = address;
    });
  }

  /** Sends the list of songs (not the songs); the tablet says which it needs. */
  async function check(mine) {
    show(busy("Asking the tablet which it needs\u2026"));
    try {
      const { data } = await api("/api/upload/check", {
        songs: songs.map((s) => ({ p: s.path, b: s.file.size, t: s.title, a: s.artist, s: s.seconds, id: s.id })),
      });
      if (run !== mine) return false;
      if (!data.songs) throw new Error("refused");
      banner("");
      plan = data;
      return true;
    } catch (e) {
      if (run !== mine) return false;
      failed(e);
      show(heading("The tablet didn\u2019t answer"), row(
        button("Try again", async () => { const again = ++run; if (await check(again)) { settle(); overview(); } }, "primary"),
        button("Cancel", () => home())));
      return false;
    }
  }

  const carryingOn = (playlist) => ({ where: "resume", id: playlist.id, name: playlist.name, keepOut: playlist.keptOut });

  /** After a check that had to be tried again. */
  function settle() {
    if (!ticked.size) ticked = new Set(all().filter((i) => !isRepeat(i) && !inPlan(i).off));
    if (plan.unfinished) choice = carryingOn(plan.unfinished);
    else if (isFolder && choice.where !== "name") choice = { where: "name", name: folder || "" };
  }

  // ------------------------------------------------------------ 2 and 2b: what will happen

  function numbers() {
    const send = toSend();
    const has = here();
    const time = howLong(bytesOf(send) / speed());
    return [
      send.length + has.length > 1 ? bar(has.length, send.length, "teal", "amber") : null,
      has.length ? number(has.length, "teal", "already on the tablet") : null,
      send.length ? number(send.length, "amber", "to send", size(bytesOf(send)) + ", " + time) : null,
    ];
  }

  function notes() {
    const repeats = all().filter(isRepeat).length;
    const off = all().filter((i) => !isRepeat(i) && !ticked.has(i)).length;
    return [
      off ? hint(count(off) + " not ticked: left out.") : null,
      repeats ? hint((repeats === 1 ? "1 song was" : repeats + " songs were") + " in there twice, so " + (repeats === 1 ? "it goes" : "each goes") + " once.") : null,
      leftOut ? hint(leftOut) : null,
    ];
  }

  function sendText() {
    const n = toSend().length;
    if (n) return "Send " + count(n);
    return choice.where === "resume" ? "Finish the playlist" : choice.where === "playlist" ? "Add to the playlist" : "Make the playlist";
  }

  function overview() {
    const send = toSend();
    const total = ticked.size;
    const parts = [];
    if (choice.where === "resume") {
      parts.push(heading("Carry on with " + quoted(choice.name)), hint("It wasn\u2019t finished last time. What arrived then is on the tablet."));
    } else if (isFolder) {
      const name = el("input", { id: "uploadName", type: "text", maxlength: "100", autocomplete: "off", placeholder: "Type a name" });
      name.value = choice.name;
      name.addEventListener("input", () => { choice.name = name.value; go.disabled = !ready(); });
      parts.push(el("label", { class: "sub", for: "uploadName" }, "Playlist name"), name, keepOut());
    }
    parts.push(heading(count(total)), ...numbers(), ...notes());
    if (!isFolder && choice.where !== "resume") parts.push(where(() => { go.textContent = sendText(); go.disabled = !ready(); go.hidden = nothing(); }));
    const nothing = () => !toSend().length && choice.where === "library";
    if (!send.length && total) parts.push(hint(total === 1 ? "It\u2019s on the tablet already, so there\u2019s nothing to send." : "They\u2019re all on the tablet already, so there\u2019s nothing to send."));
    const go = wide(sendText(), () => start(), "primary");
    go.disabled = !ready();
    go.hidden = nothing();
    parts.push(row(go, button("See the songs", () => slowly(() => choose(send.length ? "send" : "here"))), button("Cancel", () => home())));
    if (send.length && choice.where !== "library" && here().length) {
      parts.push(hint("The playlist can be played as soon as you tap Send. The last " + (send.length === 1 ? "one joins it when it arrives." : send.length.toLocaleString("en-GB") + " join it as they arrive.")));
    }
    show(...parts);
  }

  const ready = () => ticked.size > 0 && (choice.where !== "name" || !!choice.name.trim());

  /**
   * For a new playlist: kept out of Everything from the start, as with ⋮ on the tablet (decided 2026-12-26). Its songs
   * already on the tablet leave Everything too, so it says how many.
   */
  function keepOut() {
    const tick = el("input", { type: "checkbox" });
    const more = el("span", { class: "sub" });
    const say = () => {
      const has = here().length;
      more.textContent = !choice.keepOut ? "For songs that shouldn\u2019t come up by themselves, such as Christmas or football ones"
        : "Its songs only play when this playlist is chosen, or when someone asks for them" +
          (has ? ". That goes for the " + (has === 1 ? "one" : has.toLocaleString("en-GB")) + " already on the tablet too." : "");
    };
    tick.checked = !!choice.keepOut;
    tick.addEventListener("change", () => { choice.keepOut = tick.checked; say(); });
    say();
    return el("div", { class: "upOption" }, el("label", {}, tick, el("span", {}, el("b", {}, "Keep it out of Everything"), more)));
  }

  /** "Put them in a playlist too?" for songs picked one by one. */
  function where(changed) {
    const name = el("input", { type: "text", maxlength: "100", autocomplete: "off", placeholder: "Playlist name", "aria-label": "Playlist name" });
    name.value = choice.name || "";
    name.addEventListener("input", () => { choice.name = name.value; changed(); });
    const lists = el("select", { "aria-label": "Playlist" }, ...plan.playlists.map((p) => el("option", { value: p.id }, p.name + " (" + count(p.songs) + (p.keptOut ? ", kept out of Everything" : "") + ")")));
    if (choice.id) lists.value = choice.id;
    lists.addEventListener("change", () => { choice.id = lists.value; changed(); });
    const option = (value, title, text, extra) => {
      const radio = el("input", { type: "radio", name: "uploadWhere" });
      radio.checked = choice.where === value;
      radio.addEventListener("change", () => { choice.where = value; update(); changed(); if (value === "name") name.focus(); });
      return el("div", { class: "upOption" }, el("label", {}, radio, el("span", {}, el("b", {}, title), el("span", { class: "sub" }, text))), extra);
    };
    const newOne = el("div", {}, name, keepOut());
    const update = () => { newOne.hidden = choice.where !== "name"; lists.hidden = choice.where !== "playlist"; };
    update();
    return el("div", {},
      el("div", { class: "upQuestion" }, ticked.size === 1 ? "Put it in a playlist too?" : "Put them in a playlist too?"),
      option("library", "No, just the Library", "They can still come up in Everything", null),
      option("name", "A new playlist", "You type its name", newOne),
      plan.playlists.length ? option("playlist", "One already on the tablet", "You pick it from a list", lists) : null);
  }

  // ------------------------------------------------------------ 3: choose which songs

  /** A long list takes an old tablet a moment to draw. */
  async function slowly(draw) {
    if (songs.length > 200) {
      show(busy("One moment\u2026"));
      await drawn();
    }
    draw();
  }

  function choose(tab) {
    const inTab = (which) => all().filter((i) => !isRepeat(i) && isHere(i) === (which === "here"));
    const list = inTab(tab);
    const total = el("div", { class: "upTicked" });
    const allButton = button("", () => {
      const on = list.some((i) => !ticked.has(i));
      for (const i of list) if (on) ticked.add(i); else ticked.delete(i);
      choose(tab);
    }, "plain");
    const go = button("", () => start(), "primary");
    const update = () => {
      const n = list.filter((i) => ticked.has(i)).length;
      total.textContent = n.toLocaleString("en-GB") + " of " + list.length.toLocaleString("en-GB") + " ticked";
      allButton.textContent = n < list.length ? "Tick all" : "Untick all";
      go.textContent = sendText();
      go.disabled = !ready();
      go.hidden = !toSend().length && choice.where === "library";
    };
    const tabButton = (which, text) => el("button", { type: "button", "aria-pressed": String(which === tab), onclick: () => slowly(() => choose(which)) },
      text + " (" + inTab(which).length.toLocaleString("en-GB") + ")");
    show(
      heading((choice.where === "name" || choice.where === "resume") && choice.name.trim() ? choice.name : "The songs"),
      el("div", { class: "upTabs" }, tabButton("send", "To send"), tabButton("here", "Already there")),
      el("div", { class: "upTickLine" }, total, list.length ? allButton : null),
      list.length ? el("div", { class: "upList" }, ...list.map((i) => songLine(i, update))) : hint(tab === "send" ? "Nothing to send: the tablet has them all." : "The tablet has none of them."),
      row(go, button("Back", overview)),
      hint(choice.where === "library" ? "Songs you untick aren\u2019t sent." : "Songs you untick aren\u2019t sent, and don\u2019t go in the playlist."),
    );
    update();
  }

  function songLine(i, update) {
    const s = inPlan(i);
    const tick = el("input", { type: "checkbox" });
    tick.checked = ticked.has(i);
    const line = el("label", { class: tick.checked ? "" : "off" }, tick);
    tick.addEventListener("change", () => {
      if (tick.checked) ticked.add(i); else ticked.delete(i);
      line.classList.toggle("off", !tick.checked);
      update();
    });
    const more = [];
    const tag = (text, note) => more.push(el("span", { class: "tag req" }, text), el("span", { class: "sub small" }, note));
    if (s.removed) tag("REMOVED FOR GOOD", "On " + s.removed + ", so it wouldn\u2019t play by itself");
    if (s.kind === "other_version") {
      const apart = time(Math.abs(s.longerBy)) + (s.longerBy > 0 ? " longer" : " shorter");
      tag("DIFFERENT VERSION", apart + " than the one on the tablet, so both are kept");
    }
    if (s.kind === "unsure") tag("CAN\u2019T TELL", "It may already be on the tablet");
    line.append(el("span", {}, el("b", {}, s.title), el("span", { class: "sub" }, s.artist || (s.kind === "unsure" ? "No artist in the file" : "")), ...more));
    return line;
  }

  // ------------------------------------------------------------ 7 and 8: questions before anything is sent

  /** The tablet makes the playlist, or asks. [taken]: what to do when its name is taken. */
  async function start(taken) {
    const send = toSend();
    if (bytesOf(send) > plan.room) { full(); return; }
    const mine = ++run;
    show(busy("One moment\u2026"));
    let data;
    try {
      data = (await api("/api/upload/start", {
        token: plan.token, songs: [...ticked], where: choice.where, name: (choice.name || "").trim() || null, id: choice.id || null, taken: taken || null,
        keepOut: !!choice.keepOut,
      })).data;
      banner("");
    } catch (e) {
      if (run !== mine) return;
      failed(e);
      overview();
      return;
    }
    if (run !== mine) return;
    switch (data.kind) {
      case "ready":
        sendAll(send, data);
        break;
      case "clash":
        clash(data);
        break;
      case "busy":
        show(heading("Another phone is sending"), el("div", {}, data.text), hint("One phone at a time. Try again when it has finished."),
          row(button("Try again", () => start(taken), "primary"), button("Back", overview)));
        break;
      default:
        // MusicPlayer was closed on the tablet meanwhile, or the playlist picked was deleted.
        if (await check(mine)) {
          if (choice.where === "playlist" && !plan.playlists.some((p) => p.id === choice.id)) choice = { where: "library", name: "", id: (plan.playlists[0] || {}).id };
          overview();
        }
    }
  }

  function clash(c) {
    const them = isFolder ? "This folder has " + c.offered.toLocaleString("en-GB") : "You picked " + c.offered.toLocaleString("en-GB");
    const news = c.new === 0 ? ", and it has them all already." : c.new === c.offered ? ", " + (c.new === 1 ? "and it\u2019s new." : "all new.") : ", and " + (c.new === 1 ? "1 of them is new." : c.new.toLocaleString("en-GB") + " of them are new.");
    show(
      heading(quoted(c.name) + " is already on the tablet"),
      el("div", {}, "It has " + count(c.songs) + ". " + them + news),
      row(
        c.new ? wide("Add the " + (c.new === 1 ? "new song" : c.new.toLocaleString("en-GB") + " new songs"), () => start("add"), "primary") : null,
        wide("Replace its songs", () => start("replace")),
        wide("Keep both", () => start("keep")),
        wide("Cancel", overview)),
      // Its own setting stays: changing it needs the owner's PIN, on the tablet.
      c.keptOut && !choice.keepOut ? el("div", { class: "upNote" }, quoted(c.name) + " is kept out of Everything, so songs added to it are too.") : null,
      !c.keptOut && choice.keepOut ? el("div", { class: "upNote" }, quoted(c.name) + " is part of Everything and stays so if you add or replace. Keep both makes a new one that\u2019s kept out.") : null,
      hint("Adding puts the new songs at the end. Replacing makes the playlist match " + (isFolder ? "this folder" : "these songs") + ". Neither deletes any music from the tablet."),
    );
  }

  function full() {
    const send = toSend();
    const fit = [];
    let bytes = 0;
    for (const i of send) {
      bytes += songs[i].file.size;
      if (bytes > plan.room) break;
      fit.push(i);
    }
    const rest = send.length - fit.length;
    show(
      heading(fit.length ? "Not enough room for all of them" : "The tablet is full"),
      number(send.length, "", send.length === 1 ? "song to send" : "songs to send", size(bytesOf(send))),
      number(fit.length, "amber", fit.length === 1 ? "of them fits" : "of them fit", size(plan.room) + " free, with some kept spare"),
      row(
        fit.length ? wide("Send the " + fit.length.toLocaleString("en-GB") + " that fit", () => {
          const keepThese = new Set(fit);
          for (const i of send) if (!keepThese.has(i)) ticked.delete(i);
          start();
        }, "primary") : null,
        button("Back", overview), button("Cancel", () => home())),
      hint(fit.length ? "It takes them in the " + (isFolder ? "folder\u2019s order" : "order you picked them") + ". The " + others(rest) + " can be sent once there\u2019s more room."
        : "Songs can be sent once there\u2019s more room."),
    );
  }

  // ------------------------------------------------------------ 4: sending

  async function sendAll(list, ready) {
    const mine = run;
    job = { list, ready, keepOut: !!choice.keepOut, done: 0, bytes: 0, now: 0, total: bytesOf(list), refused: [], stop: false, full: false, request: null, note: "", speed: null, carriedOn: job ? job.carriedOn : 0 };
    if (ready.id && list.length) keep("upload", { id: ready.id, of: list.length, folder: isFolder });
    if (list.length) sendingScreen();
    window.addEventListener("beforeunload", stay);
    const timer = setInterval(measure, 1000);
    let gone = false;
    for (const i of list) {
      const answer = await sendOne(i);
      if (answer === "gone") { gone = true; break; }
      if (job.stop || job.full) break;
      job.bytes += songs[i].file.size;
      job.now = 0;
      job.done++;
      drawSending();
    }
    clearInterval(timer);
    window.removeEventListener("beforeunload", stay);
    if (job.speed) keep("uploadSpeed", Math.round(job.speed));
    if (run !== mine) return;
    if (gone) { carryOn(); return; }
    finish(job.stop || job.full);
  }

  const stay = (e) => { e.preventDefault(); e.returnValue = ""; };

  /** Sends one song, however many tries it takes: "ok" (sent, or refused), "stop" or "gone". */
  async function sendOne(i) {
    let wait = 1000;
    while (!job.stop) {
      const answer = await post(i);
      if (job.stop) return "stop";
      switch (answer && answer.kind) {
        case "ok": say(""); return "ok";
        case "refused": say(""); refuse(i, answer.text); return "ok";
        case "full": job.full = true; return "stop";
        case "gone": return "gone";
        case "locked": failed(new Locked()); job.stop = true; return "stop";
      }
      // The connection was lost, or it's another phone's turn. Is the song still there to be read?
      try {
        await songs[i].file.slice(0, 1).arrayBuffer();
      } catch (e) {
        refuse(i, "It couldn\u2019t be read on this phone");
        return "ok";
      }
      job.now = 0;
      say(answer && answer.kind === "busy" ? answer.text + " This carries on when it has finished." : "Waiting for the tablet. This carries on by itself.");
      while (!job.stop) {
        await pause(wait);
        if (job.stop) return "stop";
        try {
          const { data } = await api("/api/upload/state?token=" + plan.token);
          if (data.kind === "gone") return "gone";
          if (data.arrived.includes(i)) { say(""); return "ok"; } // only its answer was lost
          if (data.kind === "ready") break;
          say(data.text + " This carries on when it has finished.");
          wait = 10000;
        } catch (e) {
          if (e instanceof Locked) { failed(e); job.stop = true; return "stop"; }
          wait = Math.min(wait * 2, 10000);
        }
      }
      wait = Math.min(wait * 2, 10000);
    }
    return "stop";
  }

  function refuse(i, why) {
    job.refused.push({ title: inPlan(i).title, why });
  }

  /** The song's bytes, straight from its file; null when they didn't get there. */
  function post(i) {
    return new Promise((resolve) => {
      const request = new XMLHttpRequest();
      job.request = request;
      let heard = Date.now();
      // Back on the screen: a moment to pick up where it was before it's sent again.
      const back = () => { if (!document.hidden) heard = Date.now() - TOO_QUIET_MS + 8000; };
      const watch = setInterval(() => { if (!document.hidden && Date.now() - heard > TOO_QUIET_MS) request.abort(); }, 1000);
      const done = (answer) => { clearInterval(watch); document.removeEventListener("visibilitychange", back); job.request = null; resolve(answer); };
      document.addEventListener("visibilitychange", back);
      request.open("POST", "/api/upload/song?token=" + plan.token + "&i=" + i);
      request.setRequestHeader("Content-Type", "application/octet-stream");
      if (code) request.setRequestHeader("X-Code", code);
      request.upload.onprogress = (e) => { heard = Date.now(); job.now = e.loaded; drawSending(); };
      request.onload = () => {
        if (request.status === 403) return done({ kind: "locked" });
        try { done(JSON.parse(request.responseText)); } catch (e) { done(null); }
      };
      request.onerror = request.onabort = () => done(null);
      request.send(songs[i].file);
    });
  }

  let parts = null; // of the sending screen, changed in place

  function sendingScreen() {
    parts = { title: heading(""), bar: el("div", {}), song: el("b", {}), artist: el("div", { class: "sub" }), left: hint(""), note: el("div", { class: "upNote" }) };
    show(parts.title, parts.bar, el("div", { "aria-live": "off" }, parts.song, parts.artist), parts.left, parts.note,
      el("div", { class: "offer" }, el("b", {}, "Keep this page on the screen"),
        hint("Sending pauses if you open another app or the phone goes to sleep. If you want VLC playing, start it first, then come back here.")),
      row(button("Stop", stop)));
    drawSending();
  }

  function drawSending() {
    if (!parts || !job) return;
    const at = Math.min(job.done, job.list.length - 1);
    const song = inPlan(job.list[at]);
    const sent = Math.min(job.bytes + job.now, job.total);
    parts.title.textContent = "Sending " + (at + 1).toLocaleString("en-GB") + " of " + job.list.length.toLocaleString("en-GB");
    uploadNote("Uploading songs: " + parts.title.textContent.replace("Sending ", ""));
    parts.bar.replaceChildren(bar(sent, job.total - sent, "amber", "line"));
    parts.song.textContent = song.title;
    parts.artist.textContent = song.artist || "";
    const time = howLong((job.total - sent) / (job.speed || speed()));
    parts.left.textContent = job.note ? "" : time.charAt(0).toUpperCase() + time.slice(1) + " left";
    parts.note.textContent = job.note;
  }

  function say(note) {
    if (job.note === note) return;
    job.note = note;
    drawSending();
  }

  /** Once a second: how fast it's going, for the time left. */
  function measure() {
    const sent = job.bytes + job.now;
    const now = Date.now();
    if (job.seen && sent > job.seen.sent) {
      const rate = ((sent - job.seen.sent) * 1000) / (now - job.seen.at);
      job.speed = job.speed ? job.speed * 0.85 + rate * 0.15 : rate;
      drawSending();
    }
    job.seen = { sent, at: now };
  }

  function stop() {
    job.stop = true;
    if (job.request) job.request.abort();
    document.dispatchEvent(new Event("visibilitychange")); // ends a pause
  }

  // ------------------------------------------------------------ 5 and 6: finished, or stopped

  async function finish(stopped) {
    const mine = run;
    show(heading(stopped ? "Stopping\u2026" : "Finishing\u2026"));
    let data = null;
    for (let wait = 1000; !data && run === mine; wait = Math.min(wait * 2, 10000)) {
      try {
        data = (await api("/api/upload/finish", { token: plan.token, stopped })).data;
        banner("");
      } catch (e) {
        failed(e);
        if (e instanceof Locked) break;
        await pause(wait);
      }
    }
    if (run !== mine) return;
    if (stopped) { stoppedScreen(data); return; }
    keep("upload", null);
    const name = job.ready.name;
    const sent = data && data.kind === "finished" ? data.sent : job.list.length - job.refused.length;
    const has = here().length;
    const refused = job.refused;
    show(
      heading("\u2713 " + (name ? quoted(name) + " is on the tablet" : count(sent) + (sent === 1 ? " is" : " are") + " on the tablet"), "good"),
      name && data && data.songs != null ? el("div", {}, count(data.songs)) : null,
      has ? number(has, "", has === 1 ? "was already there" : "were already there") : null,
      sent ? number(sent, "", "sent from this phone") : null,
      refused.length ? el("div", { class: "problem" }, refused.length === 1 ? "1 song couldn\u2019t be sent:" : refused.length + " songs couldn\u2019t be sent:") : null,
      ...refused.slice(0, 20).map((r) => el("div", { class: "sub" }, r.title + ": " + r.why)),
      data && data.keptOut ? hint("It\u2019s kept out of Everything. To have it join on some dates, such as December, use \u22ee beside it on the tablet.") : null,
      hint(name ? "Play it from the tablet: Playlists, or Source on Now Playing." : sent === 1 ? "It\u2019s in the Library." : "They\u2019re in the Library."),
      row(button("Done", () => home(), "primary")),
    );
    toast(name ? quoted(name) + " is on the tablet" : count(sent) + " on the tablet");
  }

  /** This page still has the songs, so it can carry on without picking them again. */
  function stoppedScreen(data) {
    const ready = job.ready;
    const of = job.list.length;
    const sent = data && data.kind === "finished" ? data.sent : job.done;
    unfinished({
      name: ready.name, id: ready.id, sent, of, full: job.full,
      songs: data && data.songs != null ? data.songs : null,
      go: () => carryOn(true),
    });
  }

  function unfinished(u) {
    const rest = u.of - u.sent;
    show(
      heading(u.full ? "The tablet is full" : u.name ? quoted(u.name) + " isn\u2019t finished" : "Not all of them were sent"),
      bar(u.sent, rest, "amber", "line"),
      el("div", {}, u.sent.toLocaleString("en-GB") + " of " + count(u.of) + " were sent. " +
        (u.name ? (u.songs ? "The playlist already works, with " + count(u.songs) + "." : "") : u.sent ? "They\u2019re in the Library." : "")),
      el("div", {}, u.full ? "The " + others(rest) + " can be sent once there\u2019s more room."
        : u.go ? "Carry on now, or pick the same " + (isFolder ? "folder" : "songs") + " again later."
        : "To send the " + others(rest) + ", pick the same " + (u.folder ? "folder" : "songs") + " again."),
      row(
        u.go ? wide(u.full ? "Try again" : "Carry on", u.go, "primary") : wide(u.folder ? "Pick the folder" : "Pick the songs", () => pick(u.folder), "primary"),
        button("Leave it as it is", async () => {
          keep("upload", null);
          if (u.id) {
            try { await api("/api/upload/leave", { id: u.id }); } catch (e) { failed(e); }
          }
          home();
        })),
      u.full ? null : hint("If this page was only in the background, it carries on by itself when you come back."),
    );
    uploadNote(u.full ? "Upload songs: the tablet is full" : "An upload isn\u2019t finished");
  }

  /** The same songs again: the tablet is asked what it has now, and gets the rest. */
  async function carryOn(byHand) {
    const was = job;
    const ticks = ticked;
    const mine = ++run;
    if (byHand) was.carriedOn = 0;
    // The tablet keeps forgetting: MusicPlayer is being closed over and over, so staff decide.
    if (++was.carriedOn > 5) { stoppedScreen(null); return; }
    if (!(await check(mine))) return;
    ticked = new Set([...ticks].filter((i) => !isRepeat(i)));
    choice = was.ready.id ? { where: "resume", id: was.ready.id, name: was.ready.name, keepOut: was.keepOut } : { where: "library", name: "", id: null };
    job = was;
    start();
  }

  /** An upload from this phone that wasn't finished, from before the page was closed. */
  async function lookForUnfinished() {
    home();
    const last = kept("upload");
    if (!last) return;
    const mine = run;
    try {
      const { data } = await api("/api/upload/unfinished?id=" + encodeURIComponent(last.id));
      if (run !== mine) return;
      if (data.kind !== "unfinished") { keep("upload", null); return; }
      unfinished({ name: data.name, id: data.id, sent: Math.max(0, last.of - data.toCome), of: Math.max(last.of, data.toCome), songs: data.songs, folder: last.folder });
    } catch (e) { /* the page says so already if the tablet can't be reached */ }
  }

  lookForUnfinished();
})();
