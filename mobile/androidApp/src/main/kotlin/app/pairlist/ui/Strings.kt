package app.pairlist.ui

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.core.os.LocaleListCompat
import app.pairlist.R
import app.pairlist.Repo

suspend fun changeLanguage(language: String) {
	Repo.setLanguage(language)
	AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language))
}

private val labels = mapOf(
	"years" to R.string.ui_years,
	"weeks" to R.string.ui_weeks,
	"weekdays" to R.string.ui_weekdays,
	"months" to R.string.ui_months,
	"days" to R.string.ui_days,
	"Your Pairlist server" to R.string.ui_your_pairlist_server,
	"Repeat from" to R.string.ui_repeat_from,
	"Only connect to your own trusted server." to R.string.ui_only_connect_to_your_own_trusted_server,
	"Move up" to R.string.ui_move_up,
	"Move down" to R.string.ui_move_down,
	"Live updates" to R.string.ui_live_updates,
	"Last" to R.string.ui_last,
	"In the title: #project · /section · @label · p1–p4 · tomorrow 8am" to R.string.ui_in_the_title_project_section_label_p1_p4_tomorrow_,
	"File unavailable or over 5 MiB" to R.string.ui_file_unavailable_or_over_5_mib,
	"Choose date" to R.string.ui_choose_date,
	"Allow notifications in settings" to R.string.ui_allow_notifications_in_settings,
	"Invalid recovery code" to R.string.error_invalid_recovery_code,
	"File unavailable" to R.string.error_file_unavailable,
	"Incorrect password" to R.string.error_incorrect_password,
	"Sync first" to R.string.error_sync_first,
	"Server unreachable" to R.string.error_server_unreachable,
	"open" to R.string.open,
	"done" to R.string.done,
	"Retry expired. Check the server copy before recreating this task." to R.string.error_retry_expired_check_the_server_copy_before_recreating_t,
	"Sync conflict" to R.string.error_sync_conflict,
	"Allow notifications in your browser settings, then tap here." to R.string.allow_notifications_in_your_browser_settings_then_tap_h,
	"Notifications could not be restored. Tap to retry." to R.string.notifications_could_not_be_restored_tap_to_retry,
	"Invalid time zone" to R.string.error_invalid_time_zone,
	"Invalid place" to R.string.error_invalid_place,
	"Invalid date" to R.string.error_invalid_date,
	"Select a project for this section" to R.string.select_a_project_for_this_section,
	"Language" to R.string.language,
	"Welcome back" to R.string.welcome_back,
	"Create your account" to R.string.create_your_account,
	"Username" to R.string.username,
	"Password" to R.string.password,
	"Invitation code" to R.string.invitation_code,
	"Create account" to R.string.create_account,
	"Sign in" to R.string.sign_in,
	"Already registered? Sign in" to R.string.already_registered_sign_in,
	"Have an invitation? Create account" to R.string.have_an_invitation_create_account,
	"Change server" to R.string.change_server,
	"Inbox" to R.string.inbox,
	"Upcoming" to R.string.upcoming,
	"Today" to R.string.today,
	"Search" to R.string.search,
	"Completed" to R.string.completed,
	"Projects" to R.string.projects,
	"Add task" to R.string.add_task,
	"New" to R.string.text_new,
	"Manage" to R.string.manage,
	"Share" to R.string.share,
	"Search tasks, notes and projects" to R.string.search_tasks_notes_and_projects,
	"Complete" to R.string.complete,
	"Reopen" to R.string.reopen,
	"Me" to R.string.me,
	"No matching tasks" to R.string.no_matching_tasks,
	"No completed tasks yet" to R.string.no_completed_tasks_yet,
	"All clear" to R.string.all_clear,
	"Close" to R.string.close,
	"Save" to R.string.save,
	"New project" to R.string.new_project,
	"Project settings" to R.string.project_settings,
	"Project name" to R.string.project_name,
	"Share with" to R.string.share_with,
	"Partner’s username" to R.string.partner_s_username,
	"They can edit all tasks. Clear the username to revoke access." to R.string.they_can_edit_all_tasks_clear_the_username_to_revoke_ac,
	"Share all project tasks with " to R.string.share_all_project_tasks_with,
	"Remove access?" to R.string.remove_access,
	"No changes made" to R.string.no_changes_made,
	"Delete" to R.string.text_delete,
	"New task" to R.string.new_task,
	"Edit task" to R.string.edit_task,
	"Task name" to R.string.task_name,
	"Notes" to R.string.notes,
	"Project" to R.string.project,
	"Due date" to R.string.due_date,
	"Priority" to R.string.priority,
	"Urgent" to R.string.urgent,
	"High" to R.string.high,
	"Medium" to R.string.medium,
	"Normal" to R.string.normal,
	"Remind at" to R.string.remind_at,
	"Assigned to" to R.string.assigned_to,
	"Both" to R.string.both,
	"Move task and change who can see it?" to R.string.move_task_and_change_who_can_see_it,
	"Move cancelled" to R.string.move_cancelled,
	"Delete task permanently?" to R.string.delete_task_permanently,
	"Delete project permanently?" to R.string.delete_project_permanently,
	"Enable reminders" to R.string.enable_reminders,
	"Invite partner" to R.string.invite_partner,
	"Sign out" to R.string.sign_out,
	"Share this one-use code privately. It expires in 24 hours. Once they register, share a project with their username." to R.string.share_this_one_use_code_privately_it_expires_in_24_hour,
	"Allow notifications in a supported HTTPS browser." to R.string.allow_notifications_in_a_supported_https_browser,
	"Reminders enabled" to R.string.reminders_enabled,
	"Could not sync. Retrying…" to R.string.could_not_sync_retrying,
	"Repeat" to R.string.text_repeat,
	"None" to R.string.none,
	"Daily" to R.string.daily,
	"Weekdays" to R.string.weekdays,
	"Weekly" to R.string.weekly,
	"Monthly" to R.string.monthly,
	"Yearly" to R.string.yearly,
	"Last matching weekday of the month" to R.string.last_matching_weekday_of_the_month,
	"Interval" to R.string.interval,
	"From completion" to R.string.from_completion,
	"From due date" to R.string.from_due_date,
	"Next" to R.string.next,
	"Section" to R.string.section,
	"Add section" to R.string.add_section,
	"No section" to R.string.no_section,
	"Remove empty section?" to R.string.remove_empty_section,
	"Parent task" to R.string.parent_task,
	"Add subtask" to R.string.add_subtask,
	"Labels" to R.string.labels,
	"Use exact title" to R.string.use_exact_title,
	"Check date, time or interval" to R.string.check_date_time_or_interval,
	"Enter a task name" to R.string.enter_a_task_name,
	"Tomorrow 8am Make tea" to R.string.tomorrow_8am_make_tea,
	"Description" to R.string.description,
	"Title" to R.string.title,
	"Date" to R.string.date,
	"Tomorrow" to R.string.tomorrow,
	"Next week" to R.string.next_week,
	"No date" to R.string.no_date,
	"Reminder" to R.string.reminder,
	"Assign" to R.string.assign,
	"More" to R.string.more,
	"Every" to R.string.every,
	"Notifications" to R.string.notifications,
	"Mark as read" to R.string.mark_as_read,
	"Assigned by" to R.string.assigned_by,
	"No new assignments" to R.string.no_new_assignments,
	"Choose a future reminder" to R.string.choose_a_future_reminder,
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
	"Enter your partner’s registered username" to R.string.error_enter_your_partner_s_registered_username,
	"Move or delete all tasks first, including completed tasks" to R.string.error_move_or_delete_all_tasks_first_including_completed_task,
	"Task unavailable" to R.string.error_task_unavailable,
	"Task changed. Reopen it to see the latest version." to R.string.error_task_changed_reopen_it_to_see_the_latest_version,
	"Invalid request" to R.string.error_invalid_request,
	"Request failed" to R.string.error_request_failed,
	"Move or delete subtasks first" to R.string.error_move_or_delete_subtasks_first,
	"Section contains tasks" to R.string.error_section_contains_tasks,
	"Invalid parent task" to R.string.error_invalid_parent_task,
	"Local storage full. Please free some space." to R.string.local_storage_full_please_free_some_space,
	"This action requires a connection." to R.string.this_action_requires_a_connection,
	"Forgot password?" to R.string.forgot_password,
	"Review conflict" to R.string.review_conflict,
	"Sync" to R.string.sync,
	"pending" to R.string.pending,
	"Position " to R.string.position,
	"Todoist project comments" to R.string.todoist_project_comments,
	"Live background notifications" to R.string.live_background_notifications,
	"Recovery code" to R.string.recovery_code,
	"Import from Todoist" to R.string.import_from_todoist,
	"Discard the conflicting local edit and dependent edits, then load the server version?" to R.string.discard_the_conflicting_local_edit_and_dependent_edits_,
	"Reset password" to R.string.reset_password,
	"New password" to R.string.new_password,
	"Creates a one-use code valid for one year. This invalidates any previous code." to R.string.creates_a_one_use_code_valid_for_one_year_this_invalida,
	"Create code" to R.string.create_code,
	"Store this one-use code in your password manager. Resetting signs out every device." to R.string.store_this_one_use_code_in_your_password_manager_resett,
	"Sync pending changes before signing out." to R.string.sync_pending_changes_before_signing_out,
	"Favorite" to R.string.favorite,
	"Move the task, comments and files and change who can see them?" to R.string.move_the_task_comments_and_files_and_change_who_can_see,
	"All projects" to R.string.all_projects,
	"Any priority" to R.string.any_priority,
	"Anyone" to R.string.anyone,
	"Assigned to me" to R.string.assigned_to_me,
	"Other person" to R.string.other_person,
	"Unassigned" to R.string.unassigned,
	"All labels" to R.string.all_labels,
	"Any date" to R.string.any_date,
	"Overdue" to R.string.overdue,
	"Reset" to R.string.reset,
	"Previous" to R.string.previous,
	"Mo Tu We Th Fr Sa Su" to R.string.mo_tu_we_th_fr_sa_su,
	"No activity yet" to R.string.no_activity_yet,
	"Appearance" to R.string.appearance,
	"Theme" to R.string.theme,
	"System" to R.string.system,
	"Light" to R.string.light,
	"Dark" to R.string.dark,
	"Connect to view comments and attachments." to R.string.connect_to_view_comments_and_attachments,
	"Write a comment" to R.string.write_a_comment,
	"Comments and files" to R.string.comments_and_files,
	"Comment" to R.string.comment,
	"Attach file" to R.string.attach_file,
	"Remove" to R.string.remove,
	"Remove this item?" to R.string.remove_this_item,
	"Empty file or larger than 5 MiB" to R.string.empty_file_or_larger_than_5_mib,
	"task" to R.string.error_task,
	"tasks" to R.string.error_tasks,
	"section" to R.string.error_section,
	"sections" to R.string.sections,
	"project comments" to R.string.project_comments,
	"Already imported" to R.string.error_already_imported,
	"Project & sharing" to R.string.project_sharing,
	"Private" to R.string.text_private,
	"New project name" to R.string.new_project_name,
	"Pairlist username (optional)" to R.string.pairlist_username_optional,
	"This person can view and edit every task." to R.string.this_person_can_view_and_edit_every_task,
	"Notes only" to R.string.notes_only,
	"Assign to me" to R.string.assign_to_me,
	"Assign to partner" to R.string.assign_to_partner,
	"date to review" to R.string.date_to_review,
	"dates to review" to R.string.dates_to_review,
	"View tasks" to R.string.view_tasks,
	"Next occurrence" to R.string.next_occurrence,
	"Choose a Todoist backup (ZIP) or export individual projects as CSV using “Import & export”." to R.string.choose_a_todoist_backup_zip_or_export_individual_projec,
	"Choose files" to R.string.choose_files,
	"Up to 5 MiB. Pairlist reads files on your server. Projects are created only after preview." to R.string.up_to_5_mib_pairlist_reads_files_on_your_server_project,
	"Preview" to R.string.preview,
	"Select all" to R.string.select_all,
	"Deselect all" to R.string.deselect_all,
	"Import" to R.string.text_import,
	"Please wait …" to R.string.please_wait,
	"5 MiB maximum" to R.string.text_5_mib_maximum,
	"Each selected project is created separately and stays private unless you share it." to R.string.each_selected_project_is_created_separately_and_stays_p,
	"Unresolved dates, times, reminders and task comments are kept in notes. Choose the next date to start a recurrence. Attachments are not downloaded." to R.string.unresolved_dates_times_reminders_and_task_comments_are_,
	"Back" to R.string.back,
	"Share these projects?" to R.string.share_these_projects,
	"Import complete" to R.string.import_complete,
	"project" to R.string.error_project,
	"projects" to R.string.projects_alt,
	"You can undo this import here for 15 minutes if the projects remain unchanged." to R.string.you_can_undo_this_import_here_for_15_minutes_if_the_pro,
	"Undo" to R.string.undo,
	"Done" to R.string.done_alt,
	"Remove all projects from this import?" to R.string.remove_all_projects_from_this_import,
	"Projects changed or time expired. Nothing was removed." to R.string.projects_changed_or_time_expired_nothing_was_removed,
	"No projects found in this export." to R.string.no_projects_found_in_this_export,
	"Choose up to 100 distinct CSV files totalling at most 8 MiB uncompressed." to R.string.choose_up_to_100_distinct_csv_files_totalling_at_most_8,
	"Choose each project once and check file names." to R.string.choose_each_project_once_and_check_file_names,
	"Split the export into batches of up to 15,000 rows." to R.string.split_the_export_into_batches_of_up_to_15_000_rows,
	"Invalid subtask indentation." to R.string.invalid_subtask_indentation,
	"A note exceeds 4,000 characters. Check the CSV." to R.string.a_note_exceeds_4_000_characters_check_the_csv,
	"Check task titles, priorities and labels. Titles can contain up to 300 characters." to R.string.check_task_titles_priorities_and_labels_titles_can_cont,
	"Invalid Todoist export. Check your ZIP or CSV." to R.string.invalid_todoist_export_check_your_zip_or_csv,
	"Project name taken. Choose a new name." to R.string.project_name_taken_choose_a_new_name,
	"Already imported. Reload the preview." to R.string.already_imported_reload_the_preview,
	"Check the Pairlist username." to R.string.check_the_pairlist_username,
	"Connection lost. Check your projects before retrying." to R.string.connection_lost_check_your_projects_before_retrying,
	"Calendar" to R.string.calendar,
	"Favorites" to R.string.favorites,
	"Activity" to R.string.activity,
	"Filters" to R.string.filters,
	"created" to R.string.created,
	"edited" to R.string.edited,
	"completed" to R.string.completed_alt,
	"completed and repeated" to R.string.completed_and_repeated,
	"deleted" to R.string.deleted,
	"reopened" to R.string.reopened,
	"commented" to R.string.commented,
	"file attached" to R.string.file_attached,
	"file removed" to R.string.file_removed,
	"comment removed" to R.string.comment_removed,
	"User unavailable" to R.string.error_user_unavailable,
	"Not found" to R.string.error_not_found,
	"Subscription expired" to R.string.error_subscription_expired,
	"Invalid section" to R.string.error_invalid_section,
	"Unsupported row type" to R.string.error_unsupported_row_type,
	"Import changed" to R.string.error_import_changed,
	"Undo expired" to R.string.error_undo_expired,
	"Widget" to R.string.widget,
	"All done" to R.string.all_done,
	"Live" to R.string.live,
	"Stop" to R.string.stop,
	"Reminders" to R.string.reminders,
	"Task list" to R.string.task_list,
	"Invalid server" to R.string.error_invalid_server,
	"Server address" to R.string.server_address,
	"Continue" to R.string.text_continue,
	"Cancel" to R.string.cancel,
)

private val errors = mapOf(
	"Invalid recovery code" to R.string.error_invalid_recovery_code,
	"File unavailable" to R.string.error_file_unavailable,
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
	"Enter your partner’s registered username" to R.string.error_enter_your_partner_s_registered_username,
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
)

@Composable
fun tr(de: String, en: String): String {
	val id = labels[en]
	return if (id != null) stringResource(id)
	else if (LocalConfiguration.current.locales[0].language == "de") de else en
}

fun errorText(context: Context, message: String): String =
	(errors[message] ?: labels[message])?.let { context.getString(it) } ?: message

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
		today -> tr("Heute", "Today")
		today.plusDays(1) -> tr("Morgen", "Tomorrow")
		else -> day.format(datePattern(locale, if (day.year == today.year) "EEEdMMM" else "EEEdMMMyyyy"))
	}
}

@Composable
fun lastDayLabel(due: String): String {
	val locale = LocalConfiguration.current.locales[0]
	val day = runCatching { java.time.LocalDate.parse(due) }.getOrDefault(java.time.LocalDate.now())
	return tr("Letzter", "Last") + " " + day.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, locale)
}

@Composable
internal fun mediumDate(value: String): String {
	val locale = LocalConfiguration.current.locales[0]
	val day = runCatching { java.time.LocalDate.parse(value) }.getOrNull() ?: return value
	return day.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(locale))
}

// The named days of a rule in words, like ruleText in public/input.js.
internal fun ruleText(rule: String, locale: java.util.Locale): String {
	val de = locale.language == "de"
	fun weekday(n: String, style: java.time.format.TextStyle) = java.time.DayOfWeek.of(n.toInt()).getDisplayName(style, locale)
	fun nth(n: Int) = n.toString() + when {
		de -> "."
		n in 4..20 -> "th"
		else -> when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
	}
	fun monthday(item: String): String {
		val n = item.substringBefore("#")
		val kind = item.substringAfter("#", "")
		val noun = when (kind) {
			"" -> if (de) "Tag" else "day"
			"w" -> if (de) "Werktag" else "weekday"
			else -> weekday(kind, java.time.format.TextStyle.FULL)
		}
		if (n == "-1") return (if (de) "letzter " else "last ") + noun
		return nth(n.toInt()) + if (kind.isEmpty()) "" else " $noun"
	}
	return rule.substringAfter(":").split(",").joinToString { item ->
		when (rule.substringBefore(":")) {
			"weekly" -> weekday(item, java.time.format.TextStyle.SHORT).removeSuffix(".")
			"monthly" -> monthday(item)
			else -> {
				val day = item.substringAfter("/")
				val month = java.time.Month.of(item.substringBefore("/").toInt()).getDisplayName(java.time.format.TextStyle.FULL, locale)
				monthday(day) + (if (!de) " of " else if (day.all(Char::isDigit)) " " else " im ") + month
			}
		}
	}
}

@Composable
fun repeatText(task: app.pairlist.shared.Task): String {
	val locale = LocalConfiguration.current.locales[0]
	// "weekly:1,3" names the days after its unit.
	val rule = task.repeat.substringBefore(":")
	val base = when {
		task.interval > 1 -> {
			val unit = when (rule) {
				"hourly" -> tr("Stunden", "hours")
				"daily" -> tr("Tage", "days")
				"weekly" -> tr("Wochen", "weeks")
				"weekdays" -> tr("Werktage", "weekdays")
				"yearly" -> tr("Jahre", "years")
				else -> tr("Monate", "months")
			}
			stringResource(R.string.every) + " " + task.interval + " " + unit
		}
		rule == "last" -> lastDayLabel(task.due)
		rule == "hourly" -> tr("Stündlich", "Hourly")
		else -> errorText(androidx.compose.ui.platform.LocalContext.current, rule.replaceFirstChar { it.uppercase() })
	}
	return listOfNotNull(
		// The server may know rules this app does not.
		base + if (":" in task.repeat) runCatching { ": " + ruleText(task.repeat, locale) }.getOrDefault("") else "",
		if (task.fromDone != 0) stringResource(R.string.from_completion) else null,
		if (task.until.isNotEmpty()) tr("bis", "until") + " " + mediumDate(task.until) else null,
	).joinToString(" · ")
}

// Honours "Remove animations" like the web honours prefers-reduced-motion.
fun animationsOn(context: Context): Boolean =
	android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
