package id.webtoapk.template;

import android.Manifest;
import android.app.Activity;
import android.content.ContentProviderOperation;
import android.content.ContentUris;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;
import android.provider.ContactsContract;
import java.util.ArrayList;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONObject;

/** Kelompok contacts_calendar (9): CRUD kontak & kalender via ContentResolver. */
final class ProContactsCalendar {
    private final ProBridge bridge;
    private final Activity act;

    ProContactsCalendar(ProBridge bridge) {
        this.bridge = bridge;
        this.act = bridge.act;
    }

    boolean handle(String method, BridgeUtil.Args a, ProBridge.Cb cb) {
        switch (method) {
            case "queryContacts": queryContacts(a, cb); return true;
            case "insertContact": insertContact(a, cb); return true;
            case "updateContact": updateContact(a, cb); return true;
            case "deleteContact": deleteContact(a, cb); return true;
            case "listCalendars": listCalendars(cb); return true;
            case "queryEvents": queryEvents(a, cb); return true;
            case "insertEvent": insertEvent(a, cb); return true;
            case "updateEvent": updateEvent(a, cb); return true;
            case "deleteEvent": deleteEvent(a, cb); return true;
            default: return false;
        }
    }

    // ---- Kontak ----
    private void queryContacts(BridgeUtil.Args a, ProBridge.Cb cb) {
        bridge.ensurePermissions(new String[]{Manifest.permission.READ_CONTACTS},
                cb, () -> bridge.io.execute(() -> {
                    try {
                        String search = a.s("search", 0, a.s("query", ""));
                        int limit = Math.max(1, Math.min(500, a.i("limit", 50)));
                        int offset = Math.max(0, a.i("offset", 0));
                        String selection = null;
                        String[] selectionArgs = null;
                        if (search != null && !search.isEmpty()) {
                            selection = ContactsContract.Contacts.DISPLAY_NAME
                                    + " LIKE ?";
                            selectionArgs = new String[]{"%" + search + "%"};
                        }
                        JSONArray result = new JSONArray();
                        try (Cursor c = act.getContentResolver().query(
                                ContactsContract.Contacts.CONTENT_URI,
                                new String[]{ContactsContract.Contacts._ID,
                                        ContactsContract.Contacts.DISPLAY_NAME,
                                        ContactsContract.Contacts.HAS_PHONE_NUMBER,
                                        ContactsContract.Contacts.LOOKUP_KEY},
                                selection, selectionArgs,
                                ContactsContract.Contacts.DISPLAY_NAME + " ASC")) {
                            if (c != null) {
                                int skipped = 0;
                                while (c.moveToNext() && result.length() < limit) {
                                    if (skipped < offset) { skipped++; continue; }
                                    long id = c.getLong(0);
                                    JSONObject o = BridgeUtil.json(
                                            "id", id,
                                            "name", c.getString(1),
                                            "lookupKey", c.getString(3));
                                    BridgeUtil.put(o, "phones", contactPhones(id));
                                    BridgeUtil.put(o, "emails", contactEmails(id));
                                    result.put(o);
                                }
                            }
                        }
                        cb.ok(result);
                    } catch (Exception e) {
                        cb.err("native_error", BridgeUtil.errMessage(e));
                    }
                }));
    }

    private JSONArray contactPhones(long contactId) {
        JSONArray arr = new JSONArray();
        try (Cursor c = act.getContentResolver().query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.TYPE},
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID + "=?",
                new String[]{String.valueOf(contactId)}, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    arr.put(BridgeUtil.json("number", c.getString(0),
                            "type", c.getInt(1)));
                }
            }
        } catch (Exception ignored) {}
        return arr;
    }

    private JSONArray contactEmails(long contactId) {
        JSONArray arr = new JSONArray();
        try (Cursor c = act.getContentResolver().query(
                ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Email.ADDRESS,
                        ContactsContract.CommonDataKinds.Email.TYPE},
                ContactsContract.CommonDataKinds.Email.CONTACT_ID + "=?",
                new String[]{String.valueOf(contactId)}, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    arr.put(BridgeUtil.json("address", c.getString(0),
                            "type", c.getInt(1)));
                }
            }
        } catch (Exception ignored) {}
        return arr;
    }

    private java.util.List<String> stringList(BridgeUtil.Args a, String key, String singleKey) {
        java.util.List<String> out = new ArrayList<>();
        JSONArray arr = a.arr(key, -1);
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                Object item = arr.opt(i);
                if (item instanceof JSONObject) {
                    String v = ((JSONObject) item).optString(
                            "number", ((JSONObject) item).optString("address", ""));
                    if (!v.isEmpty()) out.add(v);
                } else if (item != null) {
                    out.add(String.valueOf(item));
                }
            }
        }
        String single = a.s(singleKey, null);
        if (single != null && !single.isEmpty()) out.add(single);
        return out;
    }

    private void insertContact(BridgeUtil.Args a, ProBridge.Cb cb) {
        String name = a.s("name", 0, null);
        if (name == null || name.isEmpty()) {
            cb.err("invalid_arguments", "name kontak wajib diisi.");
            return;
        }
        bridge.ensurePermissions(new String[]{Manifest.permission.WRITE_CONTACTS},
                cb, () -> bridge.io.execute(() -> {
                    try {
                        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
                        ops.add(ContentProviderOperation
                                .newInsert(ContactsContract.RawContacts.CONTENT_URI)
                                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                                .build());
                        ops.add(ContentProviderOperation
                                .newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValueBackReference(
                                        ContactsContract.Data.RAW_CONTACT_ID, 0)
                                .withValue(ContactsContract.Data.MIMETYPE,
                                        ContactsContract.CommonDataKinds
                                                .StructuredName.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds
                                        .StructuredName.DISPLAY_NAME, name)
                                .build());
                        for (String phone : stringList(a, "phones", "phone")) {
                            ops.add(ContentProviderOperation
                                    .newInsert(ContactsContract.Data.CONTENT_URI)
                                    .withValueBackReference(
                                            ContactsContract.Data.RAW_CONTACT_ID, 0)
                                    .withValue(ContactsContract.Data.MIMETYPE,
                                            ContactsContract.CommonDataKinds
                                                    .Phone.CONTENT_ITEM_TYPE)
                                    .withValue(ContactsContract.CommonDataKinds
                                            .Phone.NUMBER, phone)
                                    .withValue(ContactsContract.CommonDataKinds
                                            .Phone.TYPE,
                                            ContactsContract.CommonDataKinds
                                                    .Phone.TYPE_MOBILE)
                                    .build());
                        }
                        for (String email : stringList(a, "emails", "email")) {
                            ops.add(ContentProviderOperation
                                    .newInsert(ContactsContract.Data.CONTENT_URI)
                                    .withValueBackReference(
                                            ContactsContract.Data.RAW_CONTACT_ID, 0)
                                    .withValue(ContactsContract.Data.MIMETYPE,
                                            ContactsContract.CommonDataKinds
                                                    .Email.CONTENT_ITEM_TYPE)
                                    .withValue(ContactsContract.CommonDataKinds
                                            .Email.ADDRESS, email)
                                    .withValue(ContactsContract.CommonDataKinds
                                            .Email.TYPE,
                                            ContactsContract.CommonDataKinds
                                                    .Email.TYPE_HOME)
                                    .build());
                        }
                        String organization = a.s("organization", a.s("company", null));
                        if (organization != null) {
                            ops.add(ContentProviderOperation
                                    .newInsert(ContactsContract.Data.CONTENT_URI)
                                    .withValueBackReference(
                                            ContactsContract.Data.RAW_CONTACT_ID, 0)
                                    .withValue(ContactsContract.Data.MIMETYPE,
                                            ContactsContract.CommonDataKinds
                                                    .Organization.CONTENT_ITEM_TYPE)
                                    .withValue(ContactsContract.CommonDataKinds
                                            .Organization.COMPANY, organization)
                                    .build());
                        }
                        android.content.ContentProviderResult[] results =
                                act.getContentResolver().applyBatch(
                                        ContactsContract.AUTHORITY, ops);
                        long rawId = results.length > 0 && results[0].uri != null
                                ? ContentUris.parseId(results[0].uri) : -1;
                        cb.ok(BridgeUtil.json("inserted", true, "id", rawId,
                                "name", name));
                    } catch (Exception e) {
                        cb.err("native_error", BridgeUtil.errMessage(e));
                    }
                }));
    }

    private void updateContact(BridgeUtil.Args a, ProBridge.Cb cb) {
        long id = a.l("id", 0, -1);
        if (id < 0) {
            cb.err("invalid_arguments", "id kontak wajib diisi.");
            return;
        }
        bridge.ensurePermissions(new String[]{Manifest.permission.WRITE_CONTACTS,
                        Manifest.permission.READ_CONTACTS},
                cb, () -> bridge.io.execute(() -> {
                    try {
                        int updated = 0;
                        String name = a.s("name", null);
                        if (name != null) {
                            ContentValues values = new ContentValues();
                            values.put(ContactsContract.CommonDataKinds
                                    .StructuredName.DISPLAY_NAME, name);
                            updated += act.getContentResolver().update(
                                    ContactsContract.Data.CONTENT_URI, values,
                                    ContactsContract.Data.CONTACT_ID + "=? AND "
                                            + ContactsContract.Data.MIMETYPE + "=?",
                                    new String[]{String.valueOf(id),
                                            ContactsContract.CommonDataKinds
                                                    .StructuredName.CONTENT_ITEM_TYPE});
                        }
                        String phone = a.s("phone", null);
                        if (phone != null) {
                            ContentValues values = new ContentValues();
                            values.put(ContactsContract.CommonDataKinds.Phone.NUMBER,
                                    phone);
                            int rows = act.getContentResolver().update(
                                    ContactsContract.Data.CONTENT_URI, values,
                                    ContactsContract.Data.CONTACT_ID + "=? AND "
                                            + ContactsContract.Data.MIMETYPE + "=?",
                                    new String[]{String.valueOf(id),
                                            ContactsContract.CommonDataKinds
                                                    .Phone.CONTENT_ITEM_TYPE});
                            if (rows == 0) {
                                ContentValues insert = new ContentValues();
                                insert.put(ContactsContract.Data.CONTACT_ID, id);
                                insert.put(ContactsContract.Data.MIMETYPE,
                                        ContactsContract.CommonDataKinds
                                                .Phone.CONTENT_ITEM_TYPE);
                                insert.put(ContactsContract.CommonDataKinds
                                        .Phone.NUMBER, phone);
                                insert.put(ContactsContract.CommonDataKinds
                                        .Phone.TYPE, ContactsContract.CommonDataKinds
                                                .Phone.TYPE_MOBILE);
                                // Data kontak baru butuh raw contact; ambil dari kontak.
                                long rawId = rawContactId(id);
                                if (rawId >= 0) {
                                    insert.remove(ContactsContract.Data.CONTACT_ID);
                                    insert.put(ContactsContract.Data.RAW_CONTACT_ID,
                                            rawId);
                                    act.getContentResolver().insert(
                                            ContactsContract.Data.CONTENT_URI, insert);
                                    rows = 1;
                                }
                            }
                            updated += rows;
                        }
                        String email = a.s("email", null);
                        if (email != null) {
                            ContentValues values = new ContentValues();
                            values.put(ContactsContract.CommonDataKinds.Email.ADDRESS,
                                    email);
                            updated += act.getContentResolver().update(
                                    ContactsContract.Data.CONTENT_URI, values,
                                    ContactsContract.Data.CONTACT_ID + "=? AND "
                                            + ContactsContract.Data.MIMETYPE + "=?",
                                    new String[]{String.valueOf(id),
                                            ContactsContract.CommonDataKinds
                                                    .Email.CONTENT_ITEM_TYPE});
                        }
                        if (updated == 0) {
                            cb.err("not_found",
                                    "Kontak tidak ditemukan atau tidak ada perubahan.");
                        } else {
                            cb.ok(BridgeUtil.json("updated", true, "id", id,
                                    "rows", updated));
                        }
                    } catch (Exception e) {
                        cb.err("native_error", BridgeUtil.errMessage(e));
                    }
                }));
    }

    private long rawContactId(long contactId) {
        try (Cursor c = act.getContentResolver().query(
                ContactsContract.RawContacts.CONTENT_URI,
                new String[]{ContactsContract.RawContacts._ID},
                ContactsContract.RawContacts.CONTACT_ID + "=?",
                new String[]{String.valueOf(contactId)}, null)) {
            if (c != null && c.moveToFirst()) return c.getLong(0);
        } catch (Exception ignored) {}
        return -1;
    }

    private void deleteContact(BridgeUtil.Args a, ProBridge.Cb cb) {
        long id = a.l("id", 0, -1);
        String lookupKey = a.s("lookupKey", null);
        if (id < 0 && lookupKey == null) {
            cb.err("invalid_arguments", "id atau lookupKey kontak wajib diisi.");
            return;
        }
        bridge.ensurePermissions(new String[]{Manifest.permission.WRITE_CONTACTS},
                cb, () -> bridge.io.execute(() -> {
                    try {
                        int rows;
                        if (lookupKey != null) {
                            Uri uri = Uri.withAppendedPath(
                                    ContactsContract.Contacts.CONTENT_LOOKUP_URI,
                                    lookupKey);
                            rows = act.getContentResolver().delete(uri, null, null);
                        } else {
                            Uri uri = ContentUris.withAppendedId(
                                    ContactsContract.Contacts.CONTENT_URI, id);
                            rows = act.getContentResolver().delete(uri, null, null);
                        }
                        cb.ok(BridgeUtil.json("deleted", rows > 0, "rows", rows));
                    } catch (Exception e) {
                        cb.err("native_error", BridgeUtil.errMessage(e));
                    }
                }));
    }

    // ---- Kalender ----
    private void listCalendars(ProBridge.Cb cb) {
        bridge.ensurePermissions(new String[]{Manifest.permission.READ_CALENDAR},
                cb, () -> bridge.io.execute(() -> {
                    try {
                        JSONArray arr = new JSONArray();
                        try (Cursor c = act.getContentResolver().query(
                                CalendarContract.Calendars.CONTENT_URI,
                                new String[]{CalendarContract.Calendars._ID,
                                        CalendarContract.Calendars.NAME,
                                        CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                                        CalendarContract.Calendars.ACCOUNT_NAME,
                                        CalendarContract.Calendars.ACCOUNT_TYPE,
                                        CalendarContract.Calendars.CALENDAR_TIME_ZONE,
                                        CalendarContract.Calendars.VISIBLE,
                                        CalendarContract.Calendars.IS_PRIMARY},
                                null, null, null)) {
                            if (c != null) {
                                while (c.moveToNext()) {
                                    arr.put(BridgeUtil.json(
                                            "id", c.getLong(0),
                                            "name", c.getString(1),
                                            "displayName", c.getString(2),
                                            "accountName", c.getString(3),
                                            "accountType", c.getString(4),
                                            "timeZone", c.getString(5),
                                            "visible", c.getInt(6) != 0,
                                            "primary", !c.isNull(7)
                                                    && c.getInt(7) != 0));
                                }
                            }
                        }
                        cb.ok(arr);
                    } catch (Exception e) {
                        cb.err("native_error", BridgeUtil.errMessage(e));
                    }
                }));
    }

    private void queryEvents(BridgeUtil.Args a, ProBridge.Cb cb) {
        bridge.ensurePermissions(new String[]{Manifest.permission.READ_CALENDAR},
                cb, () -> bridge.io.execute(() -> {
                    try {
                        long now = System.currentTimeMillis();
                        long begin = a.l("beginMs", a.l("startMs",
                                a.l("fromMs", now - 30L * 24 * 3600 * 1000)));
                        long end = a.l("endMs", a.l("toMs",
                                now + 90L * 24 * 3600 * 1000));
                        int limit = Math.max(1, Math.min(500, a.i("limit", 100)));
                        long calendarId = a.l("calendarId", -1);
                        String search = a.s("search", a.s("query", ""));
                        StringBuilder selection = new StringBuilder(
                                CalendarContract.Events.DTSTART + ">=? AND "
                                        + CalendarContract.Events.DTSTART + "<=?");
                        java.util.List<String> args = new ArrayList<>();
                        args.add(String.valueOf(begin));
                        args.add(String.valueOf(end));
                        if (calendarId >= 0) {
                            selection.append(" AND ")
                                    .append(CalendarContract.Events.CALENDAR_ID)
                                    .append("=?");
                            args.add(String.valueOf(calendarId));
                        }
                        if (search != null && !search.isEmpty()) {
                            selection.append(" AND ")
                                    .append(CalendarContract.Events.TITLE)
                                    .append(" LIKE ?");
                            args.add("%" + search + "%");
                        }
                        JSONArray arr = new JSONArray();
                        try (Cursor c = act.getContentResolver().query(
                                CalendarContract.Events.CONTENT_URI,
                                new String[]{CalendarContract.Events._ID,
                                        CalendarContract.Events.CALENDAR_ID,
                                        CalendarContract.Events.TITLE,
                                        CalendarContract.Events.DESCRIPTION,
                                        CalendarContract.Events.EVENT_LOCATION,
                                        CalendarContract.Events.DTSTART,
                                        CalendarContract.Events.DTEND,
                                        CalendarContract.Events.ALL_DAY,
                                        CalendarContract.Events.EVENT_TIMEZONE,
                                        CalendarContract.Events.RRULE},
                                selection.toString(),
                                args.toArray(new String[0]),
                                CalendarContract.Events.DTSTART + " ASC")) {
                            if (c != null) {
                                while (c.moveToNext() && arr.length() < limit) {
                                    arr.put(BridgeUtil.json(
                                            "id", c.getLong(0),
                                            "calendarId", c.getLong(1),
                                            "title", c.getString(2),
                                            "description", c.getString(3),
                                            "location", c.getString(4),
                                            "beginMs", c.getLong(5),
                                            "endMs", c.isNull(6) ? null : c.getLong(6),
                                            "allDay", c.getInt(7) != 0,
                                            "timeZone", c.getString(8),
                                            "rrule", c.getString(9)));
                                }
                            }
                        }
                        cb.ok(arr);
                    } catch (Exception e) {
                        cb.err("native_error", BridgeUtil.errMessage(e));
                    }
                }));
    }

    private ContentValues eventValues(BridgeUtil.Args a, boolean forInsert) {
        ContentValues values = new ContentValues();
        if (forInsert) {
            values.put(CalendarContract.Events.CALENDAR_ID,
                    a.l("calendarId", 1));
        }
        if (a.has("title") || forInsert) {
            values.put(CalendarContract.Events.TITLE, a.s("title", 0, ""));
        }
        if (a.has("description")) {
            values.put(CalendarContract.Events.DESCRIPTION, a.s("description", ""));
        }
        if (a.has("location")) {
            values.put(CalendarContract.Events.EVENT_LOCATION, a.s("location", ""));
        }
        long begin = a.l("beginMs", a.l("startMs", a.l("start", 0)));
        if (begin > 0 || forInsert) {
            values.put(CalendarContract.Events.DTSTART,
                    begin > 0 ? begin : System.currentTimeMillis());
        }
        long end = a.l("endMs", a.l("end", 0));
        String rrule = a.s("rrule", null);
        if (rrule != null) {
            values.put(CalendarContract.Events.RRULE, rrule);
            values.put(CalendarContract.Events.DURATION,
                    a.s("duration", "PT1H"));
        } else if (end > 0 || forInsert) {
            long start = values.containsKey(CalendarContract.Events.DTSTART)
                    ? values.getAsLong(CalendarContract.Events.DTSTART)
                    : System.currentTimeMillis();
            values.put(CalendarContract.Events.DTEND,
                    end > start ? end : start + 3600000L);
        }
        values.put(CalendarContract.Events.EVENT_TIMEZONE,
                a.s("timeZone", TimeZone.getDefault().getID()));
        if (a.has("allDay") || forInsert) {
            values.put(CalendarContract.Events.ALL_DAY, a.b("allDay", false) ? 1 : 0);
        }
        return values;
    }

    private void insertEvent(BridgeUtil.Args a, ProBridge.Cb cb) {
        bridge.ensurePermissions(new String[]{Manifest.permission.WRITE_CALENDAR,
                        Manifest.permission.READ_CALENDAR},
                cb, () -> bridge.io.execute(() -> {
                    try {
                        long calendarId = a.l("calendarId", -1);
                        BridgeUtil.Args effective = a;
                        if (calendarId < 0) {
                            calendarId = primaryCalendarId();
                            if (calendarId < 0) {
                                cb.err("no_calendar",
                                        "Tidak ada kalender yang bisa ditulis.");
                                return;
                            }
                            // Salin argumen dengan calendarId hasil pencarian.
                            JSONObject copy = a.obj == null
                                    ? new JSONObject() : new JSONObject(a.obj.toString());
                            copy.put("calendarId", calendarId);
                            effective = new BridgeUtil.Args(
                                    new JSONArray().put(copy));
                        }
                        Uri uri = act.getContentResolver().insert(
                                CalendarContract.Events.CONTENT_URI,
                                eventValues(effective, true));
                        if (uri == null) {
                            cb.err("native_error", "Acara gagal dimasukkan.");
                            return;
                        }
                        long eventId = ContentUris.parseId(uri);
                        int reminder = a.i("reminderMinutes", -1);
                        if (reminder >= 0) {
                            ContentValues reminderValues = new ContentValues();
                            reminderValues.put(CalendarContract.Reminders.EVENT_ID,
                                    eventId);
                            reminderValues.put(CalendarContract.Reminders.MINUTES,
                                    reminder);
                            reminderValues.put(CalendarContract.Reminders.METHOD,
                                    CalendarContract.Reminders.METHOD_ALERT);
                            act.getContentResolver().insert(
                                    CalendarContract.Reminders.CONTENT_URI,
                                    reminderValues);
                        }
                        cb.ok(BridgeUtil.json("inserted", true, "id", eventId,
                                "uri", uri.toString()));
                    } catch (Exception e) {
                        cb.err("native_error", BridgeUtil.errMessage(e));
                    }
                }));
    }

    private long primaryCalendarId() {
        try (Cursor c = act.getContentResolver().query(
                CalendarContract.Calendars.CONTENT_URI,
                new String[]{CalendarContract.Calendars._ID,
                        CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL},
                null, null, CalendarContract.Calendars.IS_PRIMARY + " DESC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    int access = c.isNull(1) ? 0 : c.getInt(1);
                    if (access >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) {
                        return c.getLong(0);
                    }
                }
            }
        } catch (Exception ignored) {}
        return -1;
    }

    private void updateEvent(BridgeUtil.Args a, ProBridge.Cb cb) {
        long id = a.l("id", 0, -1);
        if (id < 0) {
            cb.err("invalid_arguments", "id acara wajib diisi.");
            return;
        }
        bridge.ensurePermissions(new String[]{Manifest.permission.WRITE_CALENDAR},
                cb, () -> bridge.io.execute(() -> {
                    try {
                        Uri uri = ContentUris.withAppendedId(
                                CalendarContract.Events.CONTENT_URI, id);
                        int rows = act.getContentResolver().update(uri,
                                eventValues(a, false), null, null);
                        if (rows == 0) {
                            cb.err("not_found", "Acara tidak ditemukan.");
                        } else {
                            cb.ok(BridgeUtil.json("updated", true, "id", id,
                                    "rows", rows));
                        }
                    } catch (Exception e) {
                        cb.err("native_error", BridgeUtil.errMessage(e));
                    }
                }));
    }

    private void deleteEvent(BridgeUtil.Args a, ProBridge.Cb cb) {
        long id = a.l("id", 0, -1);
        if (id < 0) {
            cb.err("invalid_arguments", "id acara wajib diisi.");
            return;
        }
        bridge.ensurePermissions(new String[]{Manifest.permission.WRITE_CALENDAR},
                cb, () -> bridge.io.execute(() -> {
                    try {
                        Uri uri = ContentUris.withAppendedId(
                                CalendarContract.Events.CONTENT_URI, id);
                        int rows = act.getContentResolver().delete(uri, null, null);
                        cb.ok(BridgeUtil.json("deleted", rows > 0, "id", id,
                                "rows", rows));
                    } catch (Exception e) {
                        cb.err("native_error", BridgeUtil.errMessage(e));
                    }
                }));
    }
}
