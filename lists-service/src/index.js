// Stremonino shared lists: a list made by one person, joined with a code, that everyone adds to
// and votes on. A member is known only by a display name and a random token (stored hashed here).
// Nothing personal is kept: no Stremio keys, debrid keys, config links or emails.

const MAX_MEMBERS = 10, MAX_ITEMS = 300, KEEP_DAYS = 180;
const ALPHA = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // no 0/O, 1/I

// The TV web version asks from a browser, which needs these. A member is known by the token it sends, never by a
// cookie, so another site's page has nothing to borrow.
const CORS = { "access-control-allow-origin": "*", "access-control-allow-headers": "authorization, content-type", "access-control-allow-methods": "GET, POST, DELETE, OPTIONS", "access-control-max-age": "86400" };
const json = (o, status = 200) => new Response(JSON.stringify(o), { status, headers: { "content-type": "application/json", ...CORS } });
const fail = (msg, status = 400) => json({ error: msg }, status);
const clean = (s, n) => String(s ?? "").replace(/[\u0000-\u001f]/g, "").trim().slice(0, n);

function rand(n, alpha) {
  const b = crypto.getRandomValues(new Uint8Array(n));
  return Array.from(b, x => alpha[x % alpha.length]).join("");
}
const id = () => rand(16, "abcdefghijklmnopqrstuvwxyz0123456789");
const code = () => rand(6, ALPHA);
async function hash(t) {
  const d = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(t));
  return Array.from(new Uint8Array(d), x => x.toString(16).padStart(2, "0")).join("");
}

async function body(req) { try { return await req.json(); } catch { return {}; } }

/** The member behind the request's token, if they're in [list]. */
async function member(env, req, list) {
  const t = (req.headers.get("authorization") || "").replace(/^Bearer\s+/i, "");
  if (t.length < 20) return null;
  return await env.DB.prepare("SELECT * FROM members WHERE token = ? AND list = ?").bind(await hash(t), list).first();
}

async function newMember(env, list, name, now) {
  const token = rand(40, "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789");
  const m = id();
  await env.DB.prepare("INSERT INTO members (id, list, name, token, joined) VALUES (?, ?, ?, ?, ?)").bind(m, list, name, await hash(token), now).run();
  return { member: m, token };
}

async function view(env, list, me) {
  const l = await env.DB.prepare("SELECT * FROM lists WHERE id = ?").bind(list).first();
  if (!l) return null;
  const members = (await env.DB.prepare("SELECT id, name, joined FROM members WHERE list = ? ORDER BY joined").bind(list).all()).results;
  const items = (await env.DB.prepare("SELECT * FROM items WHERE list = ? ORDER BY added").bind(list).all()).results;
  const votes = (await env.DB.prepare("SELECT title, member FROM votes WHERE list = ?").bind(list).all()).results;
  const names = Object.fromEntries(members.map(m => [m.id, m.name]));
  return {
    id: l.id, name: l.name, code: l.code, owner: l.owner, me: me.id, members,
    items: items.map(i => {
      const v = votes.filter(x => x.title === i.title);
      return { title: i.title, type: i.type, name: i.name, year: i.year, by: i.by, byName: names[i.by] || "someone who left",
        added: i.added, watched: i.watched, votes: v.length, voters: v.map(x => names[x.member] || "?"), mine: v.some(x => x.member === me.id) };
    }),
  };
}

async function handle(req, env) {
  const url = new URL(req.url);
  const p = url.pathname.split("/").filter(Boolean).map(decodeURIComponent);
  const now = Date.now();
  const m = req.method;

  if (p.length === 0) return json({ service: "stremonino-lists", ok: true });

  // Make a list: you're its owner.
  if (m === "POST" && p[0] === "lists" && p.length === 1) {
    const b = await body(req);
    const name = clean(b.name, 40), me = clean(b.me, 30);
    if (!name || !me) return fail("A list name and your name are needed");
    const list = id();
    let c = code();
    while (await env.DB.prepare("SELECT 1 FROM lists WHERE code = ?").bind(c).first()) c = code();
    const who = await newMember(env, list, me, now);
    await env.DB.prepare("INSERT INTO lists (id, name, code, owner, created, used) VALUES (?, ?, ?, ?, ?, ?)").bind(list, name, c, who.member, now, now).run();
    return json({ list, code: c, ...who });
  }

  // Join with a code.
  if (m === "POST" && p[0] === "join") {
    const b = await body(req);
    const c = clean(b.code, 12).toUpperCase().replace(/[^A-Z0-9]/g, ""), me = clean(b.me, 30);
    if (!c || !me) return fail("A code and your name are needed");
    const l = await env.DB.prepare("SELECT * FROM lists WHERE code = ?").bind(c).first();
    if (!l) return fail("No list has that code", 404);
    const n = (await env.DB.prepare("SELECT COUNT(*) AS n FROM members WHERE list = ?").bind(l.id).first()).n;
    if (n >= MAX_MEMBERS) return fail(`That list is full (${MAX_MEMBERS} people)`, 409);
    const who = await newMember(env, l.id, me, now);
    await env.DB.prepare("UPDATE lists SET used = ? WHERE id = ?").bind(now, l.id).run();
    return json({ list: l.id, name: l.name, ...who });
  }

  if (p[0] !== "lists" || !p[1]) return fail("Not found", 404);
  const list = p[1];
  const me = await member(env, req, list);
  if (!me) return fail("You're not in this list (it may have been deleted, or you were removed)", 403);
  const l = await env.DB.prepare("SELECT * FROM lists WHERE id = ?").bind(list).first();
  if (!l) return fail("This list was deleted", 404);
  const owner = l.owner === me.id;
  await env.DB.prepare("UPDATE lists SET used = ? WHERE id = ?").bind(now, list).run();

  if (m === "GET" && p.length === 2) return json(await view(env, list, me));

  // Add a title.
  if (m === "POST" && p[2] === "items" && p.length === 3) {
    const b = await body(req);
    const title = clean(b.title, 60), type = b.type === "series" ? "series" : "movie";
    if (!title) return fail("No title");
    const n = (await env.DB.prepare("SELECT COUNT(*) AS n FROM items WHERE list = ?").bind(list).first()).n;
    if (n >= MAX_ITEMS) return fail(`The list is full (${MAX_ITEMS} titles)`, 409);
    await env.DB.prepare("INSERT OR IGNORE INTO items (list, title, type, name, year, by, added) VALUES (?, ?, ?, ?, ?, ?, ?)")
      .bind(list, title, type, clean(b.name, 120) || title, clean(b.year, 10), me.id, now).run();
    return json(await view(env, list, me));
  }

  const item = p[3] && await env.DB.prepare("SELECT * FROM items WHERE list = ? AND title = ?").bind(list, p[3]).first();

  // Take a title off: whoever added it, or the owner.
  if (m === "DELETE" && p[2] === "items" && p[3]) {
    if (!item) return json(await view(env, list, me));
    if (item.by !== me.id && !owner) return fail("Only whoever added it, or the list's owner, can take it off", 403);
    await env.DB.batch([
      env.DB.prepare("DELETE FROM items WHERE list = ? AND title = ?").bind(list, p[3]),
      env.DB.prepare("DELETE FROM votes WHERE list = ? AND title = ?").bind(list, p[3]),
    ]);
    return json(await view(env, list, me));
  }

  // Your vote on a title, on or off.
  if (m === "POST" && p[2] === "votes" && p[3]) {
    if (!item) return fail("That title isn't on the list", 404);
    const on = await env.DB.prepare("SELECT 1 FROM votes WHERE list = ? AND title = ? AND member = ?").bind(list, p[3], me.id).first();
    await env.DB.prepare(on ? "DELETE FROM votes WHERE list = ? AND title = ? AND member = ?" : "INSERT INTO votes (list, title, member) VALUES (?, ?, ?)")
      .bind(list, p[3], me.id).run();
    return json(await view(env, list, me));
  }

  // Watched together (or not): it moves to its own section; its votes are cleared.
  if (m === "POST" && p[2] === "watched" && p[3]) {
    if (!item) return fail("That title isn't on the list", 404);
    await env.DB.batch([
      env.DB.prepare("UPDATE items SET watched = ? WHERE list = ? AND title = ?").bind(item.watched ? 0 : now, list, p[3]),
      env.DB.prepare("DELETE FROM votes WHERE list = ? AND title = ?").bind(list, p[3]),
    ]);
    return json(await view(env, list, me));
  }

  // Leave (the owner can't leave: they delete the list instead).
  if (m === "POST" && p[2] === "leave") {
    if (owner) return fail("You made this list: delete it instead", 409);
    await env.DB.batch([
      env.DB.prepare("DELETE FROM votes WHERE list = ? AND member = ?").bind(list, me.id),
      env.DB.prepare("DELETE FROM members WHERE id = ?").bind(me.id),
    ]);
    return json({ ok: true });
  }

  // The owner: a new join code, removing someone, renaming, deleting the list.
  if (!owner) return fail("Only the list's owner can do that", 403);
  if (m === "POST" && p[2] === "code") {
    let c = code();
    while (await env.DB.prepare("SELECT 1 FROM lists WHERE code = ?").bind(c).first()) c = code();
    await env.DB.prepare("UPDATE lists SET code = ? WHERE id = ?").bind(c, list).run();
    return json(await view(env, list, me));
  }
  if (m === "POST" && p[2] === "name") {
    const name = clean((await body(req)).name, 40);
    if (!name) return fail("No name");
    await env.DB.prepare("UPDATE lists SET name = ? WHERE id = ?").bind(name, list).run();
    return json(await view(env, list, me));
  }
  if (m === "DELETE" && p[2] === "members" && p[3]) {
    if (p[3] === me.id) return fail("You can't remove yourself: delete the list instead", 409);
    await env.DB.batch([
      env.DB.prepare("DELETE FROM votes WHERE list = ? AND member = ?").bind(list, p[3]),
      env.DB.prepare("DELETE FROM members WHERE id = ? AND list = ?").bind(p[3], list),
    ]);
    return json(await view(env, list, me));
  }
  if (m === "DELETE" && p.length === 2) {
    await deleteList(env, list);
    return json({ ok: true });
  }
  return fail("Not found", 404);
}

async function deleteList(env, list) {
  await env.DB.batch(["votes", "items", "members"].map(t => env.DB.prepare(`DELETE FROM ${t} WHERE list = ?`).bind(list))
    .concat(env.DB.prepare("DELETE FROM lists WHERE id = ?").bind(list)));
}

export default {
  async fetch(req, env) {
    if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });
    try { return await handle(req, env); } catch (e) { return fail("Something went wrong: " + (e && e.message || e), 500); }
  },
  // Lists nobody has opened for six months are deleted, with everything in them.
  async scheduled(_e, env) {
    const old = (await env.DB.prepare("SELECT id FROM lists WHERE used < ?").bind(Date.now() - KEEP_DAYS * 86400000).all()).results;
    for (const l of old) await deleteList(env, l.id);
  },
};
