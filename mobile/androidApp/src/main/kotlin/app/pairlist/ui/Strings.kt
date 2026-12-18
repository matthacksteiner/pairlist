package app.pairlist.ui

import android.content.Context
import android.content.res.Resources
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.core.os.LocaleListCompat
import app.pairlist.R
import app.pairlist.Repo

suspend fun changeLanguage(language: String) {
	Repo.setLanguage(language)
	AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language))
}

// The languages of the app, as their own speakers call them. Each needs a values folder and an entry in res/xml/locales_config.xml.
internal val languages = listOf("de" to "Deutsch", "en" to "English", "fr" to "Français", "es" to "Español", "it" to "Italiano", "nl" to "Nederlands")

// The language the app shows, which the quick input reads dates in. The choice in the app wins over the phone's.
internal fun appLanguage(): String =
	(AppCompatDelegate.getApplicationLocales()[0] ?: java.util.Locale.getDefault()).language

private val errors = mapOf(
	"Invalid recovery code" to R.string.error_invalid_recovery_code,
	"File unavailable" to R.string.error_file_unavailable,
	"This is not a Pairlist export" to R.string.error_invalid_pairlist_export,
	"This data comes from a newer version of Pairlist" to R.string.error_newer_pairlist_export,
	"Incorrect password" to R.string.error_incorrect_password,
	"Sync first" to R.string.error_sync_first,
	"Server unreachable" to R.string.error_server_unreachable,
	"Retry expired. Check the server copy before recreating this task." to R.string.error_retry_expired_check_the_server_copy_before_recreating_t,
	"Sync conflict" to R.string.error_sync_conflict,
	"Invalid time zone" to R.string.error_invalid_time_zone,
	"Invalid place" to R.string.error_invalid_place,
	"Invalid date" to R.string.error_invalid_date,
	"Choose a due date for repetition" to R.string.error_choose_a_due_date_for_repetition,
	"Try again in a minute" to R.string.error_try_again_in_a_minute,
	"Use 2–32 letters, numbers, dots, underscores or dashes" to R.string.error_use_2_32_letters_numbers_dots_underscores_or_dashes,
	"Use 10–200 characters for your password" to R.string.error_use_10_200_characters_for_your_password,
	"Invalid or expired invitation" to R.string.error_invalid_or_expired_invitation,
	"Username taken" to R.string.error_username_taken,
	"Incorrect username or password" to R.string.error_incorrect_username_or_password,
	"Sign in again" to R.string.error_sign_in_again,
	"Only the first account can invite" to R.string.error_only_the_first_account_can_invite,
	"Project unavailable" to R.string.error_project_unavailable,
	"Owner only" to R.string.error_owner_only,
	"Projects can only be nested four levels" to R.string.error_project_levels,
	"A project cannot be moved into itself" to R.string.error_project_into_itself,
	"Enter your partner’s registered username" to R.string.error_enter_your_partner_s_registered_username,
	"Enter registered usernames of other people" to R.string.error_enter_registered_usernames,
	"Move or delete all tasks first, including completed tasks" to R.string.error_move_or_delete_all_tasks_first_including_completed_task,
	"Task unavailable" to R.string.error_task_unavailable,
	"Task changed. Reopen it to see the latest version." to R.string.error_task_changed_reopen_it_to_see_the_latest_version,
	"Invalid request" to R.string.error_invalid_request,
	"Request failed" to R.string.error_request_failed,
	"Move or delete subtasks first" to R.string.error_move_or_delete_subtasks_first,
	"Section contains tasks" to R.string.error_section_contains_tasks,
	"Invalid parent task" to R.string.error_invalid_parent_task,
	"task" to R.string.error_task,
	"tasks" to R.string.error_tasks,
	"section" to R.string.error_section,
	"Already imported" to R.string.error_todoist_already_imported,
	"project" to R.string.error_project,
	"User unavailable" to R.string.error_user_unavailable,
	"Not found" to R.string.error_not_found,
	"Subscription expired" to R.string.error_subscription_expired,
	"Invalid section" to R.string.error_invalid_section,
	"Unsupported row type" to R.string.error_unsupported_row_type,
	"Import changed" to R.string.error_import_changed,
	"Undo expired" to R.string.error_undo_expired,
	"Invalid server" to R.string.error_invalid_server,
	"No projects" to R.string.error_todoist_no_projects,
	"Check file names and sizes" to R.string.error_todoist_check_file_names_and_sizes,
	"Duplicate or missing project" to R.string.error_todoist_duplicate_or_missing_project,
	"Too many rows" to R.string.error_todoist_too_many_rows,
	"Invalid subtask" to R.string.error_todoist_invalid_subtask,
	"Notes exceed 4000 characters" to R.string.error_todoist_notes_exceed_4000_characters,
	"Invalid task or field too long" to R.string.error_todoist_invalid_task_or_field_too_long,
	"Invalid Todoist export" to R.string.error_todoist_invalid_todoist_export,
	"Project name taken" to R.string.error_todoist_project_name_taken,
	"Check partner name" to R.string.error_todoist_check_partner_name,
	// Raised by the app itself, in the same way as the server's messages.
	"Select a project for this section" to R.string.select_a_project_for_this_section,
	"Check date, time or interval" to R.string.check_date_time_or_interval,
	"Enter a task name" to R.string.enter_a_task_name,
	"Empty file or larger than 5 MiB" to R.string.empty_file_or_larger_than_5_mib,
)

fun errorText(context: Context, message: String): String =
	errors[message]?.let { context.getString(it) } ?: message

// Looks texts up by resource id. The wording rules below are plain functions of it,
// so the unit tests can feed them from the XML files instead of Android.
internal class Say(val string: (Int, Array<out Any>) -> String, val plural: (Int, Int, Array<out Any>) -> String) {
	operator fun invoke(id: Int, vararg args: Any) = string(id, args)
	// The quantity is the first format argument too, as %d.
	fun count(id: Int, n: Int) = plural(id, n, arrayOf(n))
}

internal fun Resources.say() = Say({ id, args -> getString(id, *args) }, { id, n, args -> getQuantityString(id, n, *args) })

@Composable
internal fun rememberSay(): Say = LocalResources.current.say()

// Date text like the web: weekday and month in the UI language, locale-specific order.
internal fun datePattern(locale: java.util.Locale, skeleton: String) =
	java.time.format.DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton), locale)

fun viewDate(day: java.time.LocalDate, locale: java.util.Locale): String = day.format(datePattern(locale, "EEEEdMMMM"))

fun formatDate(value: String, locale: java.util.Locale): String =
	java.time.LocalDate.parse(value).format(datePattern(locale, "EEEdMMMyyyy"))

// Today, Tomorrow, otherwise weekday, day and month, with the year only outside the current one.
@Composable
fun shortDate(value: String, today: java.time.LocalDate = java.time.LocalDate.now()): String {
	val locale = LocalConfiguration.current.locales[0]
	val day = runCatching { java.time.LocalDate.parse(value) }.getOrNull() ?: return value
	return when (day) {
		today -> stringResource(R.string.today)
		today.plusDays(1) -> stringResource(R.string.tomorrow)
		else -> day.format(datePattern(locale, if (day.year == today.year) "EEEdMMM" else "EEEdMMMyyyy"))
	}
}

@Composable
fun lastDayLabel(due: String): String {
	val locale = LocalConfiguration.current.locales[0]
	val day = runCatching { java.time.LocalDate.parse(due) }.getOrDefault(java.time.LocalDate.now())
	return stringResource(R.string.ui_last_weekday, day.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, locale))
}

@Composable
internal fun mediumDate(value: String): String {
	val locale = LocalConfiguration.current.locales[0]
	val day = runCatching { java.time.LocalDate.parse(value) }.getOrNull() ?: return value
	return day.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(locale))
}

// The ordinal form of a number in the languages of the app, as Intl.PluralRules with type "ordinal" names it on the web.
// Android's own rules for it need API 24 and are missing in unit tests, and these few are stable.
internal fun ordinalForm(language: String, n: Int): String = when (language) {
	"en" -> when {
		n % 10 == 1 && n % 100 != 11 -> "one"
		n % 10 == 2 && n % 100 != 12 -> "two"
		n % 10 == 3 && n % 100 != 13 -> "few"
		else -> "other"
	}
	"fr" -> if (n == 1) "one" else "other"
	"it" -> if (n in setOf(8, 11, 80, 800)) "many" else "other"
	else -> "other"
}

// The named days of a rule in words, like ruleText in public/input.js.
// With dative, "last Monday" takes the form it has after "on", which some languages need.
internal fun ruleText(rule: String, locale: java.util.Locale, say: Say, dative: Boolean = false): String {
	fun weekday(n: String, style: java.time.format.TextStyle) = java.time.DayOfWeek.of(n.toInt()).getDisplayName(style, locale)
	// "3rd Monday" takes the ordinal; a day of the month alone may be a plain number, "le 15" but "le 3e jeudi".
	fun nth(n: Int, date: Boolean = false) = say(when (ordinalForm(locale.language, n)) {
		"one" -> if (date) R.string.ui_monthday_one else R.string.ui_ordinal_one
		"two" -> if (date) R.string.ui_monthday_two else R.string.ui_ordinal_two
		"few" -> if (date) R.string.ui_monthday_few else R.string.ui_ordinal_few
		"many" -> if (date) R.string.ui_monthday_many else R.string.ui_ordinal_many
		else -> if (date) R.string.ui_monthday_other else R.string.ui_ordinal_other
	}, n)
	fun monthday(item: String): String {
		val n = item.substringBefore("#")
		val kind = item.substringAfter("#", "")
		val noun = when (kind) {
			"" -> say(R.string.ui_rule_day)
			"w" -> say(R.string.ui_rule_weekday)
			else -> weekday(kind, java.time.format.TextStyle.FULL)
		}
		if (n == "-1") return say(if (dative) R.string.ui_rule_last_dative else R.string.ui_rule_last, noun)
		return if (kind.isEmpty()) nth(n.toInt(), date = true) else say(R.string.ui_rule_nth_noun, nth(n.toInt()), noun)
	}
	return rule.substringAfter(":").split(",").joinToString { item ->
		when (rule.substringBefore(":")) {
			"weekly" -> weekday(item, java.time.format.TextStyle.SHORT).removeSuffix(".")
			"monthly" -> monthday(item)
			else -> {
				val day = item.substringAfter("/")
				val month = java.time.Month.of(item.substringBefore("/").toInt()).getDisplayName(java.time.format.TextStyle.FULL, locale)
				say(if (day.all(Char::isDigit)) R.string.ui_rule_date_in_month else R.string.ui_rule_weekday_in_month, monthday(day), month)
			}
		}
	}
}

@Composable
fun repeatText(task: app.pairlist.shared.Task): String {
	val locale = LocalConfiguration.current.locales[0]
	val say = rememberSay()
	// "weekly:1,3" names the days after its unit.
	val rule = task.repeat.substringBefore(":")
	val base = when {
		task.interval > 1 -> say.count(when (rule) {
			"hourly" -> R.plurals.ui_repeat_every_hours
			"daily" -> R.plurals.ui_repeat_every_days
			"weekly" -> R.plurals.ui_repeat_every_weeks
			"weekdays" -> R.plurals.ui_repeat_every_weekdays
			"yearly" -> R.plurals.ui_repeat_every_years
			else -> R.plurals.ui_repeat_every_months
		}, task.interval)
		rule == "last" -> lastDayLabel(task.due)
		rule == "hourly" -> stringResource(R.string.ui_hourly)
		rule == "daily" -> stringResource(R.string.daily)
		rule == "weekdays" -> stringResource(R.string.weekdays)
		rule == "weekly" -> stringResource(R.string.weekly)
		rule == "monthly" -> stringResource(R.string.monthly)
		rule == "yearly" -> stringResource(R.string.yearly)
		else -> rule.replaceFirstChar { it.uppercase() }
	}
	// The server may know rules this app does not.
	val named = if (":" in task.repeat) runCatching { ruleText(task.repeat, locale, say) }.getOrNull() else null
	val until = if (task.until.isNotEmpty()) say(R.string.ui_repeat_until, mediumDate(task.until)) else null
	return listOfNotNull(
		if (named != null) say(R.string.ui_repeat_with_days, base, named) else base,
		if (task.fromDone != 0) stringResource(R.string.from_completion) else null,
		until,
	).joinToString(" · ")
}

// Honours "Remove animations" like the web honours prefers-reduced-motion.
fun animationsOn(context: Context): Boolean =
	android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
