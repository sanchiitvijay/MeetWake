package com.meetwake.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class HinglishAndFriendsTest {
    // Tuesday 17 Nov 2026, 09:40
    private val now = LocalDateTime.of(2026, 11, 17, 9, 40)
    private val cfg = Config()

    private fun detect(title: String, text: String, c: Config = cfg, senders: List<String> = emptyList(), category: String? = null) =
        MeetingParser.detect(NotifInput(title, text, category = category, postedAt = now, senders = senders), c)

    // ---------- English chat phrases ----------

    @Test fun englishChatPhrases() {
        for (t in listOf("please join", "everyone is waiting for you", "are you there?", "urgent, ping me", "quick call?", "you're needed in the meeting")) {
            assertEquals(t, Kind.RING, detect("Riya", t).kind)
        }
    }

    @Test fun strongEnglishWorksEvenWithChatOff() {
        val off = cfg.copy(broadChat = false)
        assertEquals(Kind.RING, detect("Riya", "please join, we are waiting for you", off).kind)
        assertEquals(Kind.IGNORE, detect("Riya", "are you there?", off).kind)
    }

    // ---------- Hinglish ----------

    @Test fun hinglishStrong() {
        val off = cfg.copy(broadChat = false)
        for (t in listOf("meeting join karo", "call pe aao", "jaldi join karo", "meeting shuru ho gayi", "sab wait kar rahe hai")) {
            assertEquals(t, Kind.RING, detect("Amit", t, off).kind)
        }
    }

    @Test fun hinglishChat() {
        for (t in listOf("kahan ho?", "call karo jab free ho", "baat karni hai", "online aao", "phone uthao", "utho bhai")) {
            assertEquals(t, Kind.RING, detect("Amit", t).kind)
        }
    }

    @Test fun hinglishPlainChatIgnored() {
        assertEquals(Kind.IGNORE, detect("Amit", "lunch ke baad review kar lena").kind)
    }

    @Test fun hinglishEndedIgnored() {
        assertEquals(Kind.IGNORE, detect("Amit", "meeting khatam, thanks").kind)
    }

    @Test fun hinglishCancel() {
        assertEquals(Kind.CANCEL, detect("Budget sync", "aaj ki meeting cancel ho gayi").kind)
    }

    // ---------- Hindi (Devanagari) ----------

    // ---------- Hinglish / Hindi times ----------

    @Test fun bajeWithoutHintPicksNext() {
        // 9:40 now: "11 baje" means 11:00 today.
        assertEquals(LocalDateTime.of(2026, 11, 17, 11, 0), detect("Amit", "11 baje call pe aao").meetingAt)
    }

    // ---------- friends ----------

    @Test fun friendByTitleIsIgnored() {
        val c = cfg.copy(friends = listOf("rahul"))
        val d = detect("Rahul Sharma", "bhai call karo", c)
        assertEquals(Kind.IGNORE, d.kind)
        assertEquals(true, d.reason.contains("friend"))
    }

    @Test fun friendMatchIsCaseInsensitiveSubstring() {
        val c = cfg.copy(friends = listOf("  SHARMA "))
        assertEquals(Kind.IGNORE, detect("Rahul Sharma", "join the call", c).kind)
        assertEquals(Kind.RING, detect("Priya Verma", "join the call", c).kind)
    }

    @Test fun groupChatUsesActualSenderNotGroupTitle() {
        val c = cfg.copy(friends = listOf("Rahul"))
        // Group titled with Rahul's name, but the message is from Priya: must still ring.
        assertEquals(Kind.RING, detect("Rahul, Priya, Amit", "join the call", c, senders = listOf("Priya Verma")).kind)
        // Same group, message from Rahul: ignored.
        assertEquals(Kind.IGNORE, detect("Rahul, Priya, Amit", "join the call", c, senders = listOf("Rahul Sharma")).kind)
    }

    @Test fun friendInNamePrefixLine() {
        val c = cfg.copy(friends = listOf("rahul"))
        assertEquals(Kind.IGNORE, detect("Weekend plans", "Rahul: call pe aa jao", c).kind)
    }

    @Test fun friendNameInsideMessageDoesNotCount() {
        val c = cfg.copy(friends = listOf("rahul"))
        assertEquals(Kind.RING, detect("Priya", "Rahul said join the call now", c).kind)
    }

    @Test fun friendCallStillRings() {
        val c = cfg.copy(friends = listOf("rahul"))
        assertEquals(Kind.RING, detect("Rahul Sharma", "Incoming call", c, category = "call").kind)
    }

    @Test fun meetingReminderWithFriendNameStillRings() {
        val c = cfg.copy(friends = listOf("rahul"))
        // Reminder whose meeting title contains the friend's name.
        assertEquals(Kind.RING, detect("Rahul's team sync", "Meeting starts in 10 minutes", c).kind)
        assertEquals(Kind.RING, detect("Rahul's team sync", "10:00 AM - 10:30 AM", c, category = "event").kind)
        // Invite sent by the friend.
        assertEquals(Kind.RING, detect("Rahul Sharma", "Rahul Sharma invited you to Budget sync tomorrow at 11:30 am", c).kind)
        assertEquals(Kind.RING, detect("Rahul Sharma", "Rahul started a meeting", c).kind)
    }

    @Test fun friendMessageMarkedAsMessageIsIgnored() {
        val c = cfg.copy(friends = listOf("rahul"))
        // Teams marked it as a chat, so even meeting-like words in it are the friend chatting.
        val n = NotifInput("Rahul Sharma", "meeting starts in 5 min, join na", category = "msg", postedAt = now, isMessage = true)
        assertEquals(Kind.IGNORE, MeetingParser.detect(n, c).kind)
    }

    @Test fun noFriendsMeansNoFiltering() {
        assertEquals(Kind.RING, detect("Rahul", "join the call", cfg.copy(friends = listOf("", "   "))).kind)
    }

    // ---------- chats are judged by the message only ----------

    private fun chat(group: String, text: String, sender: String? = null, c: Config = cfg) =
        MeetingParser.detect(
            NotifInput(group, text, category = "msg", postedAt = now, isMessage = true, senders = listOfNotNull(sender)), c,
        )

    @Test fun groupNameDoesNotTrigger() {
        assertEquals(Kind.IGNORE, chat("Quick sync", "haha nice, see you at lunch", "Priya Verma").kind)
        assertEquals(Kind.IGNORE, chat("Daily standup", "pushed the fix", "Amit").kind)
        assertEquals(Kind.IGNORE, chat("Call me maybe", "ok", "Amit").kind)
    }

    @Test fun groupMessageAskingToJoinStillRings() {
        assertEquals(Kind.RING, chat("Quick sync", "can you join the call?", "Priya Verma").kind)
    }

    @Test fun groupNameShownAsPrefixIsStripped() {
        // Some phones show "Group: Sender: text" as the text of a group chat.
        assertEquals(Kind.IGNORE, chat("Quick sync", "Quick sync: Priya Verma: lunch?").kind)
        assertEquals(Kind.RING, chat("Quick sync", "Quick sync: Priya Verma: join the call now").kind)
    }

    @Test fun senderNamedMeetDoesNotTrigger() {
        assertEquals(Kind.IGNORE, chat("Meet Shah", "Meet Shah: sent the doc", "Meet Shah").kind)
        assertEquals(Kind.IGNORE, detect("Meet Shah", "thanks bro").kind)
        assertEquals(Kind.RING, detect("Meet Shah", "let's meet in 5 min").kind)
    }

    @Test fun chatWithoutTypeIgnoresTitleToo() {
        // No category/MessagingStyle from Teams: still a chat, so the title "Quick sync" is not scanned.
        assertEquals(Kind.IGNORE, detect("Quick sync", "Priya: lunch?").kind)
    }

    @Test fun meetingReminderStillUsesItsTitleAndTimes() {
        assertEquals(Kind.RING, detect("Quick sync", "Starts in 5 minutes").kind)
        val d = detect("Quick sync", "10:00 AM - 10:30 AM")
        assertEquals(Kind.RING, d.kind)
        assertEquals(LocalDateTime.of(2026, 11, 17, 10, 0), d.meetingAt)
    }

    @Test fun timeInsideMessageIsNotCutAsAPrefix() {
        // "10:30" has a colon but is not a "Name:" prefix.
        assertEquals(LocalDateTime.of(2026, 11, 17, 10, 30), chat("Team", "10:30 am meeting, please join").meetingAt)
    }

    // ---------- Hinglish times ----------

    @Test fun relativeHinglish() {
        assertEquals(now.plusMinutes(10), detect("Amit", "10 min me meeting join karo").meetingAt)
        assertEquals(now.plusHours(1), detect("Amit", "1 ghante baad meeting hai, join karo").meetingAt)
    }

    @Test fun bajeWithHint() {
        assertEquals(LocalDateTime.of(2026, 11, 17, 17, 0), detect("Amit", "shaam 5 baje call karo").meetingAt)
        assertEquals(LocalDateTime.of(2026, 11, 18, 11, 0), detect("Amit", "kal subah 11 baje meeting join karo").meetingAt)
        assertEquals(LocalDateTime.of(2026, 11, 17, 15, 30), detect("Amit", "dopahar 3:30 baje meeting join karo").meetingAt)
    }

    @Test fun abhiMeansNow() {
        assertNull(detect("Amit", "abhi call pe aao").meetingAt)
    }
}
