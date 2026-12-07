package com.yogi.dhun

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity() {

    private class Row(val title: String, val sub: String, val song: Song?, val folderPath: String?, val songIndex: Int)

    private var tab = 0                 // 0 songs, 1 folders, 2 favourites
    private var folder: String? = null  // folder opened on the Folders tab
    private var query = ""
    private var rows: List<Row> = emptyList()
    private var shown: List<Song> = emptyList()
    private val favs = HashSet<Long>()
    private var asked = false
    private var loading = false

    private lateinit var count: TextView
    private lateinit var search: EditText
    private lateinit var chips: LinearLayout
    private lateinit var list: ListView
    private lateinit var empty: LinearLayout
    private lateinit var nowTitle: TextView
    private lateinit var nowSub: TextView
    private lateinit var tPos: TextView
    private lateinit var tDur: TextView
    private lateinit var seek: SeekBar
    private lateinit var playBtn: IconBtn
    private lateinit var shuffleBtn: TextView
    private lateinit var repeatBtn: TextView
    private lateinit var sleepBtn: TextView

    private var dragging = false
    private var lastId = -2L
    private val h = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refreshPlayer()
            h.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        Store.str("favs").split(',').forEach { it.toLongOrNull()?.let { id -> favs.add(id) } }
        tab = Store.int("tab", 0)

        val root = vbox().apply { setBackgroundColor(C.BG); isFocusableInTouchMode = true }

        val head = hbox().apply { setPadding(dp(18), dp(14), dp(18), dp(4)) }
        head.addView(label("Yogi Dhun", 26f, C.ACCENT, true).lin(0, WRAP, 1f))
        count = label("", 15f, C.SUB)
        head.addView(count.lin(WRAP, WRAP))
        root.addView(head)

        search = EditText(this).apply {
            hint = "Search song or singer"
            setHintTextColor(C.SUB)
            setTextColor(C.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            maxLines = 1
            background = rounded(C.CARD, dpf(16f))
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString()?.trim() ?: ""
                    rebuild()
                }
            })
        }
        root.addView(search.lin(MATCH, WRAP, l = dp(14), t = dp(8), r = dp(14)))

        chips = hbox().apply { setPadding(dp(14), dp(10), dp(14), dp(6)) }
        root.addView(chips)

        val mid = FrameLayout(this)
        list = ListView(this).apply {
            divider = null
            isFastScrollEnabled = true
            cacheColorHint = Color.TRANSPARENT
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            adapter = this@MainActivity.adapter
        }
        mid.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))
        empty = vbox().apply { gravity = Gravity.CENTER; setPadding(dp(28), dp(20), dp(28), dp(20)) }
        mid.addView(empty, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(mid.lin(MATCH, 0, 1f))

        root.addView(playerCard())
        setContentView(root)

        rebuild()
        if (Library.allowed(this)) reload() else if (savedInstanceState == null) ask()
    }

    // ---------- bottom player ----------

    private fun playerCard(): View {
        val card = card().apply { setPadding(dp(16), dp(12), dp(16), dp(12)) }
        nowTitle = label("Pick a song", 20f, C.TEXT, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        nowSub = label("", 15f, C.SUB).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        card.addView(nowTitle)
        card.addView(nowSub)

        val bar = hbox()
        tPos = label("0:00", 14f, C.SUB)
        tDur = label("0:00", 14f, C.SUB)
        seek = SeekBar(this).apply {
            max = 1000
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) tPos.text = mmss(p.toLong())
                }
                override fun onStartTrackingTouch(s: SeekBar?) { dragging = true }
                override fun onStopTrackingTouch(s: SeekBar?) {
                    dragging = false
                    PlayerService.me?.seek(s?.progress ?: 0)
                }
            })
        }
        bar.addView(tPos.lin(WRAP, WRAP))
        bar.addView(seek.lin(0, WRAP, 1f))
        bar.addView(tDur.lin(WRAP, WRAP))
        card.addView(bar.lin(MATCH, WRAP, t = dp(6)))

        val ctl = hbox().apply { gravity = Gravity.CENTER }
        val prev = IconBtn(this, IconBtn.PREV, C.TEXT, C.CARD2).apply {
            contentDescription = "Previous"
            setOnClickListener { PlayerService.send(this@MainActivity, PlayerService.A_PREV) }
        }
        playBtn = IconBtn(this, IconBtn.PLAY, Color.BLACK, C.ACCENT).apply {
            contentDescription = "Play or pause"
            setOnClickListener {
                if (Library.songs.isEmpty() && Now.queue.isEmpty()) toast("No songs yet")
                else PlayerService.send(this@MainActivity, PlayerService.A_TOGGLE)
            }
        }
        val next = IconBtn(this, IconBtn.NEXT, C.TEXT, C.CARD2).apply {
            contentDescription = "Next"
            setOnClickListener { PlayerService.send(this@MainActivity, PlayerService.A_NEXT) }
        }
        ctl.addView(prev.lin(dp(60), dp(60), r = dp(22)))
        ctl.addView(playBtn.lin(dp(76), dp(76)))
        ctl.addView(next.lin(dp(60), dp(60), l = dp(22)))
        card.addView(ctl.lin(MATCH, WRAP, t = dp(4)))

        val opts = hbox()
        shuffleBtn = button("", C.CARD2, C.TEXT) {
            Store.setBool("shuffle", !Store.bool("shuffle", false)); refreshOptions()
        }.apply { setPadding(dp(6), dp(10), dp(6), dp(10)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) }
        repeatBtn = button("", C.CARD2, C.TEXT) {
            Store.setInt("repeat", (Store.int("repeat", 1) + 1) % 3); refreshOptions()
        }.apply { setPadding(dp(6), dp(10), dp(6), dp(10)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) }
        sleepBtn = button("", C.CARD2, C.TEXT) { pickSleep() }
            .apply { setPadding(dp(6), dp(10), dp(6), dp(10)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) }
        opts.addView(shuffleBtn.lin(0, WRAP, 1f, r = dp(6)))
        opts.addView(repeatBtn.lin(0, WRAP, 1f, r = dp(6)))
        opts.addView(sleepBtn.lin(0, WRAP, 1f))
        card.addView(opts.lin(MATCH, WRAP, t = dp(10)))
        refreshOptions()
        return card
    }

    private fun refreshOptions() {
        val sh = Store.bool("shuffle", false)
        shuffleBtn.text = if (sh) "Shuffle: On" else "Shuffle: Off"
        shuffleBtn.setTextColor(if (sh) C.ACCENT else C.TEXT)
        val rep = Store.int("repeat", 1)
        repeatBtn.text = when (rep) { 1 -> "Repeat: All"; 2 -> "Repeat: One"; else -> "Repeat: Off" }
        repeatBtn.setTextColor(if (rep != 0) C.ACCENT else C.TEXT)
    }

    private fun pickSleep() {
        if (!Now.playing) { toast("Start a song first"); return }
        val mins = intArrayOf(0, 10, 20, 30, 45, 60, 90)
        val names = Array(mins.size) { if (mins[it] == 0) "Off" else "Stop after ${mins[it]} minutes" }
        AlertDialog.Builder(this)
            .setTitle("Sleep timer")
            .setItems(names) { _, i -> PlayerService.send(this, PlayerService.A_SLEEP, mins[i]) }
            .show()
    }

    private fun refreshPlayer() {
        val svc = PlayerService.me
        var s = Now.cur()
        if (s == null) {
            // nothing queued yet: show the song from last time
            val last = Store.long("lastId", -1L)
            s = Library.songs.firstOrNull { it.id == last }
        }
        val id = s?.id ?: -1L
        if (id != lastId) {
            lastId = id
            nowTitle.text = s?.title ?: "Pick a song"
            nowSub.text = s?.artist ?: ""
            adapter.notifyDataSetChanged()
        }
        playBtn.kind = if (Now.playing) IconBtn.PAUSE else IconBtn.PLAY
        val dur = svc?.dur() ?: (s?.dur ?: 0L).toInt()
        val pos = svc?.pos() ?: if (s != null && Now.cur() == null) Store.int("lastPos", 0) else 0
        if (!dragging) {
            if (seek.max != dur && dur > 0) seek.max = dur
            seek.progress = pos
            tPos.text = mmss(pos.toLong())
        }
        tDur.text = mmss(dur.toLong())
        val left = Now.sleepAt - System.currentTimeMillis()
        if (Now.sleepAt > 0 && left > 0) {
            sleepBtn.text = String.format(Locale.US, "Sleep: %d min", (left + 59999) / 60000)
            sleepBtn.setTextColor(C.ACCENT)
        } else {
            sleepBtn.text = "Sleep timer"
            sleepBtn.setTextColor(C.TEXT)
        }
    }

    // ---------- library ----------

    private fun ask() {
        if (Build.VERSION.SDK_INT < 23) return
        asked = true
        val p = ArrayList<String>()
        p.add(Library.permission())
        if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(p.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (Library.allowed(this)) reload() else rebuild()
    }

    private fun reload() {
        if (loading) return
        loading = true
        Thread {
            Library.load(applicationContext)
            runOnUiThread {
                loading = false
                lastId = -2L
                rebuild()
            }
        }.start()
    }

    private fun match(s: Song): Boolean {
        if (query.isEmpty()) return true
        val q = query.lowercase(Locale.getDefault())
        return s.title.lowercase(Locale.getDefault()).contains(q) || s.artist.lowercase(Locale.getDefault()).contains(q)
    }

    /** Works out what the list shows for the current tab, folder and search text. */
    private fun rebuild() {
        chips.removeAllViews()
        val names = arrayOf("Songs", "Folders", "★ Favourites")
        for (i in names.indices) {
            chips.addView(chip(names[i], tab == i) {
                tab = i
                folder = null
                Store.setInt("tab", i)
                rebuild()
            })
        }

        val all = Library.songs
        count.text = if (all.isEmpty()) "" else "${all.size} songs"
        val out = ArrayList<Row>()
        val songs = ArrayList<Song>()
        val f = folder
        if (tab == 1 && f == null) {
            val groups = LinkedHashMap<String, ArrayList<Song>>()
            for (s in all) if (match(s)) groups.getOrPut(s.folderPath) { ArrayList() }.add(s)
            for ((path, l) in groups.entries.sortedBy { it.value[0].folder.lowercase(Locale.getDefault()) }) {
                out.add(Row(l[0].folder, "${l.size} songs", null, path, -1))
            }
        } else {
            if (tab == 1) out.add(Row("‹  All folders", "", null, null, -1))
            for (s in all) {
                if (!match(s)) continue
                if (tab == 1 && s.folderPath != f) continue
                if (tab == 2 && !favs.contains(s.id)) continue
                out.add(Row(s.title, s.artist + "  ·  " + mmss(s.dur), s, null, songs.size))
                songs.add(s)
            }
        }
        rows = out
        shown = songs
        adapter.notifyDataSetChanged()

        empty.removeAllViews()
        val msg: String? = when {
            !Library.allowed(this) -> "Yogi Dhun plays the songs saved on this phone.\n\nIt needs permission to see your music files. Nothing leaves the phone."
            !Library.loaded -> "Looking for songs…"
            all.isEmpty() -> "No songs found on this phone.\n\nCopy MP3 files into the Music folder, then open Yogi Dhun again."
            tab == 2 && songs.isEmpty() && query.isEmpty() -> "No favourites yet.\n\nTap the star beside a song to keep it here."
            out.isEmpty() || (tab != 1 && songs.isEmpty()) -> "Nothing matches “$query”."
            else -> null
        }
        if (msg == null) {
            empty.visibility = View.GONE
            list.visibility = View.VISIBLE
        } else {
            list.visibility = View.GONE
            empty.visibility = View.VISIBLE
            empty.addView(label(msg, 18f, C.SUB).apply { gravity = Gravity.CENTER })
            if (!Library.allowed(this)) {
                empty.addView(button("Allow music access") { allowClicked() }.lin(WRAP, WRAP, t = dp(18)))
            }
        }
    }

    private fun allowClicked() {
        if (Build.VERSION.SDK_INT < 23) return
        // asked before and Android no longer shows the question: send the user to the app's settings page
        if (asked && !shouldShowRequestPermissionRationale(Library.permission())) {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                toast("Open Permissions and allow Music and audio")
            } catch (_: Exception) {
            }
        } else {
            ask()
        }
    }

    private fun toggleFav(s: Song) {
        if (!favs.remove(s.id)) favs.add(s.id)
        Store.setStr("favs", favs.joinToString(","))
        if (tab == 2) rebuild() else adapter.notifyDataSetChanged()
    }

    private fun rowClicked(r: Row) {
        val s = r.song
        if (s != null) {
            Now.queue = shown
            PlayerService.send(this, PlayerService.A_PLAY, r.songIndex)
        } else {
            folder = r.folderPath
            rebuild()
            list.setSelection(0)
        }
    }

    private class Holder(val box: LinearLayout, val title: TextView, val sub: TextView, val star: TextView)

    private val adapter = object : BaseAdapter() {
        override fun getCount(): Int = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val ctx = this@MainActivity
            val hd: Holder
            if (convertView == null) {
                val box = hbox().apply {
                    background = ripple(C.CARD, 16f)
                    setPadding(dp(16), dp(12), dp(6), dp(12))
                }
                val txt = vbox()
                val title = label("", 19f, C.TEXT, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
                val sub = label("", 15f, C.SUB).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
                txt.addView(title)
                txt.addView(sub)
                val star = label("☆", 28f, C.SUB).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(2), dp(12), dp(2))
                }
                box.addView(txt.lin(0, WRAP, 1f))
                box.addView(star.lin(WRAP, WRAP))
                val wrap = FrameLayout(ctx).apply { setPadding(dp(14), dp(4), dp(14), dp(4)) }
                wrap.addView(box, FrameLayout.LayoutParams(MATCH, WRAP))
                hd = Holder(box, title, sub, star)
                wrap.tag = hd
            } else {
                hd = convertView.tag as Holder
            }
            val r = rows[position]
            val s = r.song
            val current = s != null && s.id == lastId
            hd.title.text = r.title
            hd.title.setTextColor(if (current) C.ACCENT else C.TEXT)
            hd.sub.text = r.sub
            hd.sub.visibility = if (r.sub.isEmpty()) View.GONE else View.VISIBLE
            if (s != null) {
                val fav = favs.contains(s.id)
                hd.star.visibility = View.VISIBLE
                hd.star.text = if (fav) "★" else "☆"
                hd.star.setTextColor(if (fav) C.ACCENT else C.SUB)
                hd.star.contentDescription = if (fav) "Remove from favourites" else "Add to favourites"
                hd.star.setOnClickListener { toggleFav(s) }
            } else {
                hd.star.visibility = View.GONE
                hd.star.setOnClickListener(null)
            }
            hd.box.setOnClickListener { rowClicked(r) }
            return hd.box.parent as View
        }
    }

    // ---------- lifecycle ----------

    override fun onResume() {
        super.onResume()
        // permission may have been granted from the settings page; new songs may have been copied
        if (Library.allowed(this) && !loading) reload()
        refreshOptions()
        h.removeCallbacks(tick)
        h.post(tick)
    }

    override fun onPause() {
        super.onPause()
        h.removeCallbacks(tick)
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when {
            tab == 1 && folder != null -> { folder = null; rebuild() }
            query.isNotEmpty() -> search.setText("")
            else -> super.onBackPressed()
        }
    }
}
