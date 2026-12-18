/*
 * File: ContactStore.kt
 * WHAT: Reads ALL the details of one contact entry (names, numbers, emails, addresses, company, birthday, note, photo),
 *       saves a new or edited contact, and copies, moves or deletes contact entries between sources.
 * WHY:  - [OWNER] Any Phone has its own contact editor. The phone's own editor was handed over with an intent before, and
 *         that crashed when the phone had no editor to answer. Writing the data ourselves has no such dependency.
 *       - [OWNER] "No source choice in the editor. Instead, selected contacts can be copied or moved to any source from
 *         any source." That is the copy / move code below. A new contact is simply saved on the phone itself.
 *       - ContactsRepo only reads what the lists need (name and numbers); the heavier reads live here so that scrolling a
 *         long list never pays for them.
 * HOW:  every change is ONE batch (ContentProviderOperation list): Android applies it all or nothing, so a failed save
 *       can never leave a half-written contact behind.
 * TAGS: [OWNER] editor, copy, move. [COMMON] reading and writing the contacts database.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Bitmap, BitmapFactory, ContentProviderOperation, ContentUris, Context, ContactsContract, Uri

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import java.io.ByteArrayOutputStream

object ContactStore {

    /** Everything the editor shows for one contact entry. Lists are editable by the editor screen. */
    class Full {
        var first = ""
        var last = ""
        var display = ""
        val numbers = ArrayList<PhoneNum>()
        val emails = ArrayList<String>()
        val addresses = ArrayList<String>()
        var company = ""
        var title = ""
        var birthday = ""
        var note = ""
        var photo: ByteArray? = null      // new photo bytes chosen in the editor (JPEG)
        var photoChanged = false          // true when [photo] must be written (or removed, when [photo] is null)
    }

    /** A place a contact can be saved to. [type] and [name] are null for the phone's own storage. */
    class Target(val label: String, val type: String?, val name: String?)

    // The kinds of data rows the editor owns. Other kinds (WhatsApp rows, IM, ...) are never touched by a save.
    private val OWNED = arrayOf(
        StructuredName.CONTENT_ITEM_TYPE, Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE,
        StructuredPostal.CONTENT_ITEM_TYPE, Organization.CONTENT_ITEM_TYPE, Note.CONTENT_ITEM_TYPE
    )

    // ---- reading --------------------------------------------------------------------------------

    /** Reads every detail of one contact entry. Safe to call from a background thread. */
    fun load(ctx: Context, rawId: Long): Full {
        val f = Full()
        try {
            ctx.contentResolver.query(
                Data.CONTENT_URI,
                arrayOf(Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3, Data.DATA4),
                "${Data.RAW_CONTACT_ID}=?", arrayOf(rawId.toString()), null
            )?.use { c ->
                while (c.moveToNext()) {
                    val v1 = c.getString(1).orEmpty()
                    when (c.getString(0)) {
                        StructuredName.CONTENT_ITEM_TYPE -> if (f.display.isEmpty() && f.first.isEmpty() && f.last.isEmpty()) {
                            f.display = v1
                            f.first = c.getString(2).orEmpty()
                            f.last = c.getString(3).orEmpty()
                        }
                        Phone.CONTENT_ITEM_TYPE -> if (v1.isNotBlank()) f.numbers.add(PhoneNum(v1, c.getInt(2), c.getString(3).orEmpty()))
                        Email.CONTENT_ITEM_TYPE -> if (v1.isNotBlank()) f.emails.add(v1)
                        StructuredPostal.CONTENT_ITEM_TYPE -> if (v1.isNotBlank()) f.addresses.add(v1)
                        Organization.CONTENT_ITEM_TYPE -> if (f.company.isEmpty() && f.title.isEmpty()) {
                            f.company = v1
                            f.title = c.getString(4).orEmpty()          // Organization.TITLE is DATA4
                        }
                        Note.CONTENT_ITEM_TYPE -> if (f.note.isEmpty()) f.note = v1
                        Event.CONTENT_ITEM_TYPE -> if (c.getInt(2) == Event.TYPE_BIRTHDAY && f.birthday.isEmpty()) f.birthday = v1
                    }
                }
            }
        } catch (e: Exception) {
            // no permission or a busy database: the editor shows what was read so far
        }
        // A contact that has only a display name (typical for SIM contacts) is edited through the first-name box.
        if (f.first.isEmpty() && f.last.isEmpty() && f.display.isNotEmpty()) f.first = f.display
        return f
    }

    /** The full-size photo of a combined contact, as bytes, or null. */
    private fun photoOf(ctx: Context, contactId: Long): ByteArray? {
        if (contactId <= 0) return null
        return try {
            val uri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
            ContactsContract.Contacts.openContactPhotoInputStream(ctx.contentResolver, uri, true)?.use { it.readBytes() }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Turns a picture the owner picked into a square JPEG of at most 512 px, which is plenty for a contact photo and
     * small enough for the contacts database. Returns null if the picture cannot be read.
     */
    fun photoBytes(ctx: Context, uri: Uri): ByteArray? {
        try {
            val bounds = BitmapFactory.Options()
            bounds.inJustDecodeBounds = true
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / sample > 1200 && bounds.outHeight / sample > 1200) sample *= 2   // decode big pictures smaller: saves memory
            val opts = BitmapFactory.Options()
            opts.inSampleSize = sample
            val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
            val side = minOf(bmp.width, bmp.height)
            val square = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
            val target = minOf(side, 512)
            val small = if (side > target) Bitmap.createScaledBitmap(square, target, target, true) else square
            val out = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG, 88, out)
            return out.toByteArray()
        } catch (e: Exception) {
            return null
        }
    }

    // ---- writing --------------------------------------------------------------------------------

    private fun newData(rawId: Long, isNew: Boolean): ContentProviderOperation.Builder {
        val b = ContentProviderOperation.newInsert(Data.CONTENT_URI)
        // For a brand-new contact the raw-contact row is operation 0 of the batch; its id does not exist yet, so the
        // batch refers to it by position ("back reference"). For an existing contact the id is known.
        if (isNew) b.withValueBackReference(Data.RAW_CONTACT_ID, 0) else b.withValue(Data.RAW_CONTACT_ID, rawId)
        return b
    }

    /** Adds the insert operations for every detail in [f]. [simOnly] keeps just a name and one number (what a SIM can hold). */
    private fun addRows(ops: ArrayList<ContentProviderOperation>, rawId: Long, isNew: Boolean, f: Full, simOnly: Boolean) {
        if (f.first.isNotBlank() || f.last.isNotBlank()) {
            ops.add(
                newData(rawId, isNew).withValue(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(StructuredName.GIVEN_NAME, f.first.trim())
                    .withValue(StructuredName.FAMILY_NAME, f.last.trim()).build()
            )
        }
        for (n in (if (simOnly) f.numbers.take(1) else f.numbers)) {
            if (n.value.isBlank()) continue
            val b = newData(rawId, isNew).withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                .withValue(Phone.NUMBER, n.value.trim()).withValue(Phone.TYPE, n.type)
            if (n.type == Phone.TYPE_CUSTOM) b.withValue(Phone.LABEL, n.label)
            ops.add(b.build())
        }
        if (simOnly) return
        for (e in f.emails) {
            if (e.isBlank()) continue
            ops.add(newData(rawId, isNew).withValue(Data.MIMETYPE, Email.CONTENT_ITEM_TYPE)
                .withValue(Email.ADDRESS, e.trim()).withValue(Email.TYPE, Email.TYPE_OTHER).build())
        }
        for (a in f.addresses) {
            if (a.isBlank()) continue
            ops.add(newData(rawId, isNew).withValue(Data.MIMETYPE, StructuredPostal.CONTENT_ITEM_TYPE)
                .withValue(StructuredPostal.FORMATTED_ADDRESS, a.trim()).withValue(StructuredPostal.TYPE, StructuredPostal.TYPE_HOME).build())
        }
        if (f.company.isNotBlank() || f.title.isNotBlank()) {
            ops.add(newData(rawId, isNew).withValue(Data.MIMETYPE, Organization.CONTENT_ITEM_TYPE)
                .withValue(Organization.COMPANY, f.company.trim()).withValue(Organization.TITLE, f.title.trim())
                .withValue(Organization.TYPE, Organization.TYPE_WORK).build())
        }
        if (f.note.isNotBlank()) {
            ops.add(newData(rawId, isNew).withValue(Data.MIMETYPE, Note.CONTENT_ITEM_TYPE).withValue(Note.NOTE, f.note.trim()).build())
        }
        if (f.birthday.isNotBlank()) {
            ops.add(newData(rawId, isNew).withValue(Data.MIMETYPE, Event.CONTENT_ITEM_TYPE)
                .withValue(Event.START_DATE, f.birthday.trim()).withValue(Event.TYPE, Event.TYPE_BIRTHDAY).build())
        }
        val photo = f.photo
        if (f.photoChanged && photo != null) {
            ops.add(newData(rawId, isNew).withValue(Data.MIMETYPE, Photo.CONTENT_ITEM_TYPE).withValue(Photo.PHOTO, photo).build())
        }
    }

    /**
     * Saves a contact. [rawId] <= 0 makes a NEW contact in [target] (null = the phone's own storage); otherwise the existing
     * entry is edited in place. Returns the entry's id, or -1 when Android refused (no permission, read-only source...).
     * Must run on a background thread.
     */
    fun save(ctx: Context, rawId: Long, f: Full, target: Target?, simOnly: Boolean = false): Long {
        val isNew = rawId <= 0
        val ops = ArrayList<ContentProviderOperation>()
        if (isNew) {
            val t = target ?: localTarget()
            ops.add(
                ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                    .withValue(RawContacts.ACCOUNT_TYPE, t.type).withValue(RawContacts.ACCOUNT_NAME, t.name).build()
            )
        } else {
            // Replace only the kinds of rows the editor owns; WhatsApp rows and the like stay exactly as they are.
            val marks = OWNED.joinToString(",") { "?" }
            ops.add(
                ContentProviderOperation.newDelete(Data.CONTENT_URI)
                    .withSelection("${Data.RAW_CONTACT_ID}=? AND ${Data.MIMETYPE} IN ($marks)", arrayOf(rawId.toString()) + OWNED).build()
            )
            if (!simOnly) {
                ops.add(
                    ContentProviderOperation.newDelete(Data.CONTENT_URI)
                        .withSelection(
                            "${Data.RAW_CONTACT_ID}=? AND ${Data.MIMETYPE}=? AND ${Data.DATA2}=?",
                            arrayOf(rawId.toString(), Event.CONTENT_ITEM_TYPE, Event.TYPE_BIRTHDAY.toString())
                        ).build()
                )
                if (f.photoChanged) {
                    ops.add(
                        ContentProviderOperation.newDelete(Data.CONTENT_URI)
                            .withSelection("${Data.RAW_CONTACT_ID}=? AND ${Data.MIMETYPE}=?", arrayOf(rawId.toString(), Photo.CONTENT_ITEM_TYPE)).build()
                    )
                }
            }
        }
        addRows(ops, rawId, isNew, f, simOnly)
        return try {
            val res = ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            if (isNew) ContentUris.parseId(res[0].uri!!) else rawId
        } catch (e: Exception) {
            -1L
        }
    }

    /** The phone's own storage, as the phone names it: the most common local account seen among the contacts, else none. */
    fun localTarget(): Target {
        val local = ContactsRepo.all.filter { ContactsRepo.isPhoneAccount(it.account) && it.account.isNotBlank() }
            .groupBy { it.account to it.accountName }.maxByOrNull { it.value.size }?.key
        return if (local != null) Target("Phone", local.first, local.second) else Target("Phone", null, null)
    }

    // ---- sources a contact can be copied or moved to ------------------------------------------------

    /**
     * DECISION: the places a contact can be saved to: the phone's own storage, each Google account, and each SIM that is in the
     * phone. Messaging apps (WhatsApp, Telegram...) are left out: they own their entries and would drop ours. SIMs that are
     * not in the phone are left out too, because nothing can be written to a card that is not there.
     */
    fun targets(ctx: Context): List<Target> {
        val out = ArrayList<Target>()
        out.add(localTarget())
        for (a in ContactsRepo.accounts(ctx)) {
            if (a.type == "com.google" && a.name.isNotBlank()) out.add(Target(a.name, a.type, a.name))      // [OWNER] account name only
            else if (ContactsRepo.isSimAccount(a.type) && Sims.simTag(a.name).slot != 0) {
                out.add(Target(Sims.simTag(a.name).text, a.type, a.name))
            } else if (!ContactsRepo.isPhoneAccount(a.type) && !ContactsRepo.isMessenger(a.type) && !ContactsRepo.isSimAccount(a.type) &&
                a.type != "com.google" && a.type.isNotBlank() && a.name.isNotBlank()
            ) {
                out.add(Target("${ContactsRepo.sourceLabel(a.type)} (${a.name})", a.type, a.name))
            }
        }
        return out.distinctBy { (it.type ?: "") + "|" + (it.name ?: "") }
    }

    /** True when [p] already lives in [t] (copying it there would only make a duplicate). */
    fun isIn(p: Person, t: Target): Boolean = p.account == (t.type ?: "") && p.accountName == (t.name ?: "")

    /**
     * Copies (or, with [move], moves) contact entries into [t]. Returns "copied, skipped, failed" counts.
     * A moved entry is deleted only AFTER its copy was saved, so a failure can never lose a contact.
     * Must run on a background thread.
     */
    fun transfer(ctx: Context, people: List<Person>, t: Target, move: Boolean): Triple<Int, Int, Int> {
        var done = 0
        var skipped = 0
        var failed = 0
        val toSim = ContactsRepo.isSimAccount(t.type.orEmpty())
        for (p in people) {
            if (isIn(p, t)) { skipped++; continue }
            val f = load(ctx, p.rawId)
            if (!toSim) {
                val photo = photoOf(ctx, p.contactId)
                if (photo != null) {
                    f.photo = photo
                    f.photoChanged = true
                }
            }
            val id = save(ctx, -1L, f, t, toSim)
            if (id <= 0) { failed++; continue }
            if (move && !delete(ctx, listOf(p.rawId))) failed++ else done++
        }
        return Triple(done, skipped, failed)
    }

    /** Deletes contact entries. Returns true when Android accepted every deletion. */
    fun delete(ctx: Context, rawIds: List<Long>): Boolean {
        var ok = true
        for (id in rawIds) {
            try {
                if (ctx.contentResolver.delete(ContentUris.withAppendedId(RawContacts.CONTENT_URI, id), null, null) <= 0) ok = false
            } catch (e: Exception) {
                ok = false
            }
        }
        return ok
    }
}
