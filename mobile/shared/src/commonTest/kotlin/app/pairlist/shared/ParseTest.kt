package app.pairlist.shared

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Expected values were produced by running public/input.js (the oracle) on the same input.
private val now = LocalDateTime(2026, 12, 13, 16, 0)
private val projects = listOf(Project(2, "Mein Haus"))
private val sections = listOf(Section(2, "Küche"))

private fun parse(text: String, at: LocalDateTime = now, selected: Long = 0) =
	parseTask(text, projects, at, sections, selected)

private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) = LocalDateTime(y, m, d, h, min)

class ParseTest {
	@Test
	fun germanAndEnglishScheduling() {
		val t = parse("morgen 8uhr Tee aufstellen p1 #Mein Haus /Küche @Alex @Tee")
		assertEquals("Tee aufstellen", t.title)
		assertEquals(2L, t.project)
		assertEquals("Küche", t.section)
		assertEquals("@Alex @Tee", t.labels)
		assertEquals(1, t.priority)
		assertEquals("2026-12-14T08:00", t.alarm)
		assertEquals("2026-12-14T20:30", parse("tomorrow at 8:30 pm Tea").alarm)
		assertEquals("2026-12-31", parse("31.12.2026 um 21:00 feiern").due)
		assertTrue(parse("31.02.2027 feiern").invalid)
		assertEquals("missing", parse("Tee #missing").unknown)
		assertEquals("2026-12-14T09:00", parse("jeden Montag um 9 Uhr Tee").alarm)
		assertEquals("weekly", parse("every Monday at 9am Tea").repeat)
		assertEquals("2026-12-14", parse("jeden Werktag Tee").due)
		assertEquals("2026-12-25", parse("jeden letzten Freitag im Monat Tee").due)
		assertEquals(3, parse("alle 3 Tage Tee").interval)
		assertTrue(parse("jeden! 3 Tage Tee").fromDone)
	}

	@Test
	fun recognizedPartsAreMarkedWhereTheyStand() {
		fun marked(text: String) = parse(text).marks.map { text.substring(it.start, it.end) }
		assertEquals(listOf("morgen 8uhr", "p1", "#Mein Haus", "/Küche", "@Alex", "@Tee"),
			marked("  Tee morgen 8uhr p1 #Mein Haus kochen /Küche @Alex @Tee "))
		assertEquals(listOf("jeden! 3 Tage", "um 9"), marked("jeden! 3 Tage Tee um 9"))
		assertEquals(emptyList(), marked("Fix #123 in /etc"))
		// A phrase around another part leaves that part out.
		assertEquals(listOf("every month at 14 on the 4th monday"), marked("every month at 14 on the 4th monday"))
		assertEquals(listOf("jeden", "#Mein Haus", "Montag"), marked("Tee jeden #Mein Haus Montag"))
	}

	@Test
	fun inboxMovesATaskOutOfTheSelectedProject() {
		val t = parseTask("Tee #Eingang /Küche", listOf(Project(0, "Eingang")), now, sections, 2)
		assertEquals(0L, t.project)
		assertEquals("", t.section)
	}

	@Test
	fun literalReferencesCoexistWithMarkers() {
		assertEquals("Fix #123 login redirect", parse("Fix #123 login redirect").title)
		assertEquals("/etc backup prüfen", parse("/etc backup prüfen").title)
		assertEquals("backup /etc/hosts", parse("backup /etc/hosts #Mein Haus").title)
		assertEquals("Fix #123", parse("Fix #123 #Mein Haus /Küche").title)
		assertEquals(2L, parse("Fix #123 #Mein Haus /Küche").project)
	}

	@Test
	fun onlyExistingSectionsOfSelectedProjectConsumeSlash() {
		val secs = listOf(Section(1, "milk"), Section(2, "Home"), Section(2, "Home Office"))
		fun input(s: String, p: Long = 2) = parseTask(s, listOf(Project(1, "Shop")), now, secs, p)
		for (title in listOf("buy /milk", "see /var/log", "Fix #123", "check /Home/files")) {
			val t = input(title)
			assertEquals(title, t.title)
			assertEquals("", t.section)
		}
		val t = input("call /Home Office now")
		assertEquals("Home Office", t.section)
		assertEquals("call now", t.title)
		assertEquals("Home", input("call /home now").section)
		assertEquals("milk", input("buy /milk", 1).section)
		assertEquals("Home Office", input("/home office tidy").section)
		assertEquals("milk", input("buy /milk #Shop").section)
		assertEquals("buy", input("buy /milk #Shop").title)
		assertEquals("buy /milk", input("buy /milk /Home").title)
		assertEquals("buy /Home", input("buy /Home", 0).title)
	}

	@Test
	fun invalidCalendarDates() {
		val a = parse("31.02.")
		assertTrue(a.invalid)
		assertEquals("2027-03-03", a.due)
		assertTrue(parse("29.02. x").invalid)
		assertEquals("2027-03-01", parse("29.02. x").due)
		assertEquals("2028-02-29", parse("29.02.2028 x").due)
		assertFalse(parse("29.02.2028 x").invalid)
		assertTrue(parse("13.13.2027 x").invalid)
		assertTrue(parse("2027-02-30 x").invalid)
		assertEquals("2027-03-02", parse("2027-02-30 x").due)
		assertEquals("2027-01-01", parse("01.01. x").due)
		assertEquals("2026-12-24", parse("am 24.12. 18:00 x").due)
		assertEquals("2027-01-05", parse("on 5.1. x").due)
	}

	@Test
	fun timeRollover() {
		val late = parse("heute 23:59", at(2026, 12, 13, 23, 58))
		assertEquals("2026-12-13", late.due)
		assertEquals("2026-12-13T23:59", late.alarm)
		// "heute" never rolls over, even when the time has passed
		assertEquals("2026-12-13T23:59", parse("heute 23:59", at(2026, 12, 13, 23, 59)).alarm)
		// Monday 2026-12-14
		assertEquals("2026-12-21T09:00", parse("montag 9 uhr", at(2026, 12, 14, 9, 0)).alarm)
		assertEquals("2026-12-21", parse("montag 9 uhr", at(2026, 12, 14, 10, 0)).due)
		assertEquals("2026-12-21T09:00", parse("montag um 9", at(2026, 12, 14, 10, 0)).alarm)
		assertEquals("2026-12-14T09:00", parse("montag 9 uhr", at(2026, 12, 14, 8, 0)).alarm)
		// a bare time that has passed goes to tomorrow
		assertEquals("2026-12-14T08:00", parse("täglich 8 Uhr Tee").alarm)
		assertEquals("2026-12-13T10:00", parse("every Sunday 10:00", at(2026, 12, 13, 8, 0)).alarm)
	}

	@Test
	fun weekdaysRule() {
		// Saturday 2026-12-12
		val sat = at(2026, 12, 12, 10, 0)
		val w = parse("jeden werktag", sat)
		assertEquals("weekdays", w.repeat)
		assertEquals("2026-12-14", w.due)
		assertEquals("2026-12-14T17:00", parse("every weekday at 5pm x", at(2026, 12, 12, 16, 0)).alarm)
		assertEquals("2026-12-21", parse("samstag jeden werktag x").due)
		val two = parse("every 2 weekdays")
		assertEquals("weekdays", two.repeat)
		assertEquals(2, two.interval)
		assertEquals("2026-12-14", two.due)
	}

	@Test
	fun cycleBounds() {
		val big = parse("every 400 days")
		assertTrue(big.invalid)
		assertEquals(400, big.interval)
		assertEquals("daily", big.repeat)
		assertTrue(parse("every 0 days").invalid)
		assertFalse(parse("every 365 days").invalid)
		assertEquals("yearly", parse("alle 2 Jahre x").repeat)
		assertEquals("monthly", parse("every 2 months x").repeat)
		assertEquals("weekly", parse("alle 2 Wochen x").repeat)
	}

	@Test
	fun twelveHourClock() {
		assertEquals("2026-12-14T12:00", parse("12pm Mittag").alarm)
		assertEquals("Mittag", parse("12pm Mittag").title)
		assertEquals("2026-12-14T00:00", parse("12am Nacht").alarm)
		assertFalse(parse("12am Nacht").invalid)
		val b = parse("13pm x")
		assertTrue(b.invalid)
		assertEquals("2026-12-14T13:00", b.alarm)
		assertTrue(parse("0am x").invalid)
		assertEquals("2026-12-14T00:00", parse("0am x").alarm)
	}

	@Test
	fun priorityNeedsExactToken() {
		val t = parse("p5 aufgabe")
		assertEquals("p5 aufgabe", t.title)
		assertNull(t.priority)
		assertEquals(4, parse("aufgabe P4").priority)
		assertEquals("aufgabe", parse("aufgabe P4").title)
	}

	@Test
	fun lastWeekdayOfMonth() {
		// Saturday 2026-12-26 -> last Friday of December already passed
		assertEquals("2027-01-29", parse("jeden letzten Freitag im Monat Tee", at(2026, 12, 26, 16, 0)).due)
		val s = parse("every last Sunday of the month x")
		assertEquals("2026-12-27", s.due)
		assertEquals("last", s.repeat)
		// a cycle wins the repeat, but the last-weekday phrase still moves the date
		val c = parse("jeden letzten montag alle 2 wochen")
		assertEquals("weekly", c.repeat)
		assertEquals(2, c.interval)
		assertEquals("2026-12-28", c.due)
	}

	@Test
	fun caseAndUmlautsAndWhitespace() {
		assertEquals("2026-12-15", parse("ÜBERMORGEN Tee").due)
		assertEquals("Tee", parse("ÜBERMORGEN Tee").title)
		assertEquals("2026-12-15T07:05", parse("Übermorgen 7:05 Tee").alarm)
		assertEquals("daily", parse("TÄGLICH Tee").repeat)
		assertEquals("daily", parse("Taeglich Tee").repeat)
		assertEquals("2026-12-14", parse("Tee morgen").due)
		assertEquals("Tee", parse("Tee morgen").title)
		assertEquals("a b", parse("  a   b  ").title)
		assertEquals("@ä-b @c_d", parse("Tee @ä-b @ä-b @c_d").labels)
		assertEquals("monthly", parse("monatlich x").repeat)
		assertEquals("2026-12-13", parse("monatlich x").due)
	}

	@Test
	fun projectMarkers() {
		val a = parse("Tee #Mein haus #x")
		assertEquals(2L, a.project)
		assertEquals("Tee #x", a.title)
		assertNull(a.unknown)
		val b = parse("Tee #x #Mein Haus")
		assertEquals("x", b.unknown)
		assertEquals(2L, b.project)
		assertEquals("Tee #x", b.title)
		val c = parse("Tee #")
		assertEquals("", c.unknown)
		assertEquals("Tee #", c.title)
	}

	@Test
	fun noDateMeansEmptyDue() {
		val t = parse("nur ein Titel")
		assertEquals("", t.due)
		assertEquals("", t.alarm)
		assertEquals("", t.repeat)
		assertEquals(1, t.interval)
		assertFalse(t.fromDone)
	}

	@Test
	fun alarmMillisUsesGivenZone() {
		val vienna = TimeZone.of("Europe/Vienna")
		assertEquals(1797231600000L, localAlarmMillis("2026-12-14T08:00", vienna))
		assertEquals(1797235200000L, localAlarmMillis("2026-12-14T08:00", TimeZone.UTC))
		assertEquals(0L, localAlarmMillis("", vienna))
	}
}
