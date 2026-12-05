function doGet(e) {
  const resource = (e && e.parameter && e.parameter.resource) || "posts";
  const category = (e && e.parameter && e.parameter.category) || "ALL";
  const actor = (e && e.parameter && e.parameter.username) || "";

  if (resource === "posts") {
    const sheet = getOrCreateSheet_("Posts", ["id", "author", "category", "body", "likes", "createdAt", "commentsJson", "likedByUsersJson"]);
    const rows = readRowsAsObjects_(sheet).filter(function(item) {
      return category === "ALL" || String(item.category) === String(category);
    }).map(function(item) {
      const likedUsers = safeParseStringArray_(item.likedByUsersJson);
      const likesCount = likedUsers.length > 0 ? likedUsers.length : Number(item.likes || 0);
      return {
        id: String(item.id || ""),
        author: String(item.author || "Warga"),
        category: String(item.category || "ANNOUNCEMENT"),
        body: String(item.body || ""),
        likes: likesCount,
        likedByMe: actor ? likedUsers.indexOf(actor) !== -1 : false,
        imagePath: null,
        imageUrl: null,
        createdAt: Number(item.createdAt || Date.now()),
        isSynced: true,
        comments: safeParseJsonArray_(item.commentsJson)
      };
    });
    return jsonResponse_({ ok: true, data: rows, error: null });
  }

  if (resource === "chat") {
    const sheet = getOrCreateSheet_("Messages", ["id", "threadId", "sender", "message", "createdAt"]);
    const rows = readRowsAsObjects_(sheet);
    return jsonResponse_({ ok: true, data: rows, error: null });
  }

  return jsonResponse_({ ok: false, data: null, error: "Resource tidak dikenal" });
}

function doPost(e) {
  try {
    const raw = (e && e.postData && e.postData.contents) ? e.postData.contents : "{}";
    const body = JSON.parse(raw);
    const action = body.action || "";

    if (action === "create_post") {
      const p = body.post || {};
      const sheet = getOrCreateSheet_("Posts", ["id", "author", "category", "body", "likes", "createdAt", "commentsJson", "likedByUsersJson"]);
      const id = String(p.id || ("post_" + Date.now()));
      const createdAt = Number(p.createdAt || Date.now());
      sheet.appendRow([
        id,
        String(p.author || "Warga"),
        String(p.category || "ANNOUNCEMENT"),
        String(p.body || ""),
        Number(p.likes || 0),
        createdAt,
        "[]",
        "[]"
      ]);
      return jsonResponse_({
        ok: true,
        data: {
          id: id,
          author: String(p.author || "Warga"),
          category: String(p.category || "ANNOUNCEMENT"),
          body: String(p.body || ""),
          likes: Number(p.likes || 0),
          likedByMe: Boolean(p.likedByMe),
          imagePath: null,
          imageUrl: null,
          createdAt: createdAt,
          isSynced: true,
          comments: []
        },
        error: null
      });
    }

    if (action === "toggle_like") {
      const postId = String(body.postId || "");
      const actor = String(body.username || "anonymous_user").trim() || "anonymous_user";
      const found = findPostRowById_(postId);
      if (!found) {
        return jsonResponse_({ ok: false, data: null, error: "Postingan tidak ditemukan" });
      }
      const likedUsers = safeParseStringArray_(found.obj.likedByUsersJson);
      const existingIdx = likedUsers.indexOf(actor);
      let nextLikedByMe = false;
      if (existingIdx >= 0) {
        likedUsers.splice(existingIdx, 1);
        nextLikedByMe = false;
      } else {
        likedUsers.push(actor);
        nextLikedByMe = true;
      }
      const nextLikes = likedUsers.length;
      const likesColIdx = found.colMap.likes !== undefined ? found.colMap.likes + 1 : 5;
      const likedUsersColIdx = ensureColumn_(found.sheet, found.colMap, "likedByUsersJson");
      found.sheet.getRange(found.rowIndex, likesColIdx).setValue(nextLikes);
      found.sheet.getRange(found.rowIndex, likedUsersColIdx).setValue(JSON.stringify(likedUsers));

      const updated = rowToPostObj_(found.sheet, found.rowIndex, found.colMap);
      updated.likes = nextLikes;
      updated.likedByMe = nextLikedByMe;
      return jsonResponse_({ ok: true, data: updated, error: null });
    }

    if (action === "add_comment") {
      const postId = String(body.postId || "");
      const comment = body.comment || {};
      const found = findPostRowById_(postId);
      if (!found) {
        return jsonResponse_({ ok: false, data: null, error: "Postingan tidak ditemukan" });
      }
      const comments = safeParseJsonArray_(found.obj.commentsJson);
      comments.push({
        id: String(comment.id || ("cmt_" + Date.now())),
        author: String(comment.author || "Warga"),
        text: String(comment.text || ""),
        timeAgo: String(comment.timeAgo || "baru saja"),
        likes: Number(comment.likes || 0),
        likedByMe: Boolean(comment.likedByMe),
        createdAt: Number(comment.createdAt || Date.now())
      });
      const commentsColIdx = found.colMap.commentsJson !== undefined ? found.colMap.commentsJson + 1 : 7;
      found.sheet.getRange(found.rowIndex, commentsColIdx).setValue(JSON.stringify(comments));
      const updated = rowToPostObj_(found.sheet, found.rowIndex, found.colMap);
      updated.comments = comments;
      return jsonResponse_({ ok: true, data: updated, error: null });
    }

    if (action === "delete_post") {
      const postId = String(body.postId || "");
      const found = findPostRowById_(postId);
      if (!found) {
        return jsonResponse_({ ok: false, data: null, error: "Postingan tidak ditemukan" });
      }
      found.sheet.deleteRow(found.rowIndex);
      return jsonResponse_({ ok: true, data: true, error: null });
    }

    if (action === "send_message") {
      const sheet = getOrCreateSheet_("Messages", ["id", "threadId", "sender", "message", "createdAt"]);
      const id = "msg_" + Date.now();
      const createdAt = Number(body.createdAt || Date.now());
      sheet.appendRow([
        id,
        String(body.threadId || "default"),
        String(body.sender || "Warga"),
        String(body.message || ""),
        createdAt
      ]);
      return jsonResponse_({ ok: true, data: { id: id, createdAt: createdAt }, error: null });
    }

    return jsonResponse_({ ok: false, data: null, error: "Action tidak didukung: " + action });
  } catch (err) {
    return jsonResponse_({ ok: false, data: null, error: String(err) });
  }
}

function ensureColumn_(sheet, colMap, colName) {
  if (colMap[colName] !== undefined) {
    return colMap[colName] + 1;
  }
  const nextCol = sheet.getLastColumn() + 1;
  sheet.getRange(1, nextCol).setValue(colName);
  colMap[colName] = nextCol - 1;
  return nextCol;
}

function findPostRowById_(postId) {
  if (!postId) return null;
  const sheet = getOrCreateSheet_("Posts", ["id", "author", "category", "body", "likes", "createdAt", "commentsJson", "likedByUsersJson"]);
  const values = sheet.getDataRange().getValues();
  if (values.length <= 1) return null;
  const headers = values[0];
  const colMap = {};
  headers.forEach(function(h, idx) { colMap[h] = idx; });
  const idCol = colMap.id;
  if (idCol === undefined) return null;
  for (let r = 1; r < values.length; r++) {
    if (String(values[r][idCol]) === postId) {
      const obj = {};
      headers.forEach(function(h, idx) { obj[h] = values[r][idx]; });
      return { sheet: sheet, rowIndex: r + 1, colMap: colMap, obj: obj };
    }
  }
  return null;
}

function rowToPostObj_(sheet, rowIndex, colMap) {
  const row = sheet.getRange(rowIndex, 1, 1, sheet.getLastColumn()).getValues()[0];
  const getVal = function(key, fallback) {
    const idx = colMap[key];
    return idx !== undefined ? row[idx] : fallback;
  };
  const likedUsers = safeParseStringArray_(getVal("likedByUsersJson", "[]"));
  return {
    id: String(getVal("id", "")),
    author: String(getVal("author", "Warga")),
    category: String(getVal("category", "ANNOUNCEMENT")),
    body: String(getVal("body", "")),
    likes: likedUsers.length > 0 ? likedUsers.length : Number(getVal("likes", 0)),
    likedByMe: false,
    imagePath: null,
    imageUrl: null,
    createdAt: Number(getVal("createdAt", Date.now())),
    isSynced: true,
    comments: safeParseJsonArray_(getVal("commentsJson", "[]"))
  };
}

function getOrCreateSheet_(name, headers) {
  const ss = SpreadsheetApp.getActiveSpreadsheet() || SpreadsheetApp.create("Babakan09_DB");
  let sheet = ss.getSheetByName(name);
  if (!sheet) {
    sheet = ss.insertSheet(name);
    sheet.appendRow(headers);
  }
  return sheet;
}

function readRowsAsObjects_(sheet) {
  const values = sheet.getDataRange().getValues();
  if (values.length <= 1) return [];
  const headers = values[0];
  const out = [];
  for (let r = 1; r < values.length; r++) {
    const obj = {};
    for (let c = 0; c < headers.length; c++) {
      obj[headers[c]] = values[r][c];
    }
    out.push(obj);
  }
  return out;
}

function safeParseStringArray_(raw) {
  try {
    const parsed = JSON.parse(raw || "[]");
    if (!Array.isArray(parsed)) return [];
    return parsed.map(function(x) { return String(x); });
  } catch (e) {
    return [];
  }
}

function safeParseJsonArray_(raw) {
  try {
    const parsed = JSON.parse(raw || "[]");
    return Array.isArray(parsed) ? parsed : [];
  } catch (e) {
    return [];
  }
}

function jsonResponse_(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
