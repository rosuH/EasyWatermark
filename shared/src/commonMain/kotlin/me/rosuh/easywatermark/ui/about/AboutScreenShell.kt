package me.rosuh.easywatermark.ui.about

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.about_credit_designer
import me.rosuh.easywatermark.shared.generated.resources.about_credit_developer
import me.rosuh.easywatermark.shared.generated.resources.about_follow_wallpaper
import me.rosuh.easywatermark.shared.generated.resources.about_prefer_in_app_gallery
import me.rosuh.easywatermark.shared.generated.resources.about_show_bounds
import me.rosuh.easywatermark.shared.generated.resources.about_title_about
import me.rosuh.easywatermark.shared.generated.resources.about_title_credits
import me.rosuh.easywatermark.shared.generated.resources.about_title_feed_back
import me.rosuh.easywatermark.shared.generated.resources.about_title_info
import me.rosuh.easywatermark.shared.generated.resources.about_title_open_source
import me.rosuh.easywatermark.shared.generated.resources.about_title_privacy
import me.rosuh.easywatermark.shared.generated.resources.about_title_rating
import me.rosuh.easywatermark.shared.generated.resources.about_title_settings
import me.rosuh.easywatermark.shared.generated.resources.about_title_update_log
import me.rosuh.easywatermark.shared.generated.resources.about_title_version
import me.rosuh.easywatermark.ui.LocalAboutBackArmed
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmListRow
import me.rosuh.easywatermark.ui.kit.containers.EwmListRowGroup
import me.rosuh.easywatermark.ui.kit.containers.EwmListRowTrailing
import me.rosuh.easywatermark.ui.kit.containers.EwmListRowValue
import me.rosuh.easywatermark.ui.kit.containers.EwmListSwitchRow
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.EwmScreenTheme
import org.jetbrains.compose.resources.stringResource

/** The credit names: proper names, never translated (About "致谢"). */
private const val CreditDeveloperName = "rosu"
private const val CreditDesignerName = "tovi"

/**
 * The About page (design system v21, About and AboutDesktop; ADR-0046-D1, D2, D3): a settings
 * page of four ListRow groups (information, settings, about, credits) under the page TopBar. It is
 * an overlay over a composed Launch or Editor (`ProductShellHost`); always the dark set, whatever
 * the system setting (owner's decision, amends ADR-0042-D3).
 *
 * Every row that leaves the app goes through [onOpenLink] with its URL ([AboutLinks]); only the
 * rating target differs per platform ([rateUrl]: the store app on Android and iOS, the project
 * page on Desktop). The version row only shows the number (D3). The privacy row opens the policy
 * in the UI language (D2).
 *
 * Switch rows show by platform: [followWallpaper] null hides "Follow wallpaper colors" (iOS,
 * Desktop, Android before 12 or without dynamic colour); [preferInAppGallery] null hides "Use
 * in-app gallery" (everything but Android). Toggling takes effect at once.
 *
 * [topBarStartInset] is the room the window keeps at the bar's start (macOS traffic lights);
 * [topBarTopInset] lowers the bar onto the lights' row.
 */
@Composable
fun AboutScreen(
    version: String,
    rateUrl: String,
    showBounds: Boolean,
    onToggleBounds: (Boolean) -> Unit,
    onOpenSource: () -> Unit,
    onOpenLink: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    followWallpaper: Boolean? = null,
    onToggleFollowWallpaper: (Boolean) -> Unit = {},
    preferInAppGallery: Boolean? = null,
    onTogglePreferInAppGallery: (Boolean) -> Unit = {},
    topBarStartInset: Dp = 0.dp,
    topBarTopInset: Dp = 0.dp,
) {
    EwmScreenTheme(EwmColorMode.Dark) {
        val privacyUrl = AboutLinks.privacyPolicy(Locale.current.language)
        AboutPageFrame(
            title = stringResource(Res.string.about_title_about),
            onBack = onBack,
            backTestTag = "aboutBack",
            columnTestTag = { large -> if (large) "aboutLargeLayout" else "aboutCompactLayout" },
            modifier = modifier,
            backArmed = LocalAboutBackArmed.current,
            topBarStartInset = topBarStartInset,
            topBarTopInset = topBarTopInset,
        ) {
            EwmListRowGroup(title = stringResource(Res.string.about_title_info)) {
                EwmListRow(
                    title = stringResource(Res.string.about_title_version),
                    icon = EwmIcons.Version,
                    value = EwmListRowValue.Number(version),
                )
                EwmListRow(
                    title = stringResource(Res.string.about_title_rating),
                    icon = EwmIcons.Rate,
                    trailing = EwmListRowTrailing.External,
                    onClick = { onOpenLink(rateUrl) },
                )
                EwmListRow(
                    title = stringResource(Res.string.about_title_feed_back),
                    icon = EwmIcons.Feedback,
                    trailing = EwmListRowTrailing.External,
                    onClick = { onOpenLink(AboutLinks.ISSUES) },
                )
            }
            EwmListRowGroup(title = stringResource(Res.string.about_title_settings)) {
                if (followWallpaper != null) {
                    EwmListSwitchRow(
                        title = stringResource(Res.string.about_follow_wallpaper),
                        checked = followWallpaper,
                        onCheckedChange = onToggleFollowWallpaper,
                        modifier = Modifier.testTag("aboutSwitchRow"),
                        icon = EwmIcons.WallpaperColor,
                    )
                }
                EwmListSwitchRow(
                    title = stringResource(Res.string.about_show_bounds),
                    checked = showBounds,
                    onCheckedChange = onToggleBounds,
                    modifier = Modifier.testTag("aboutSwitchRow"),
                    icon = EwmIcons.Bounds,
                )
                if (preferInAppGallery != null) {
                    EwmListSwitchRow(
                        title = stringResource(Res.string.about_prefer_in_app_gallery),
                        checked = preferInAppGallery,
                        onCheckedChange = onTogglePreferInAppGallery,
                        modifier = Modifier.testTag("aboutSwitchRow"),
                        icon = EwmIcons.Gallery,
                    )
                }
            }
            EwmListRowGroup(title = stringResource(Res.string.about_title_about)) {
                EwmListRow(
                    title = stringResource(Res.string.about_title_update_log),
                    icon = EwmIcons.Changelog,
                    trailing = EwmListRowTrailing.External,
                    onClick = { onOpenLink(AboutLinks.RELEASES) },
                )
                EwmListRow(
                    title = stringResource(Res.string.about_title_open_source),
                    modifier = Modifier.testTag("aboutOpenSourceRow"),
                    icon = EwmIcons.Licenses,
                    trailing = EwmListRowTrailing.Chevron,
                    onClick = onOpenSource,
                )
                EwmListRow(
                    title = stringResource(Res.string.about_title_privacy),
                    icon = EwmIcons.Privacy,
                    trailing = EwmListRowTrailing.External,
                    onClick = { onOpenLink(privacyUrl) },
                )
            }
            EwmListRowGroup(title = stringResource(Res.string.about_title_credits)) {
                EwmListRow(
                    title = stringResource(Res.string.about_credit_developer),
                    icon = EwmIcons.Developer,
                    value = EwmListRowValue.Text(CreditDeveloperName),
                    trailing = EwmListRowTrailing.External,
                    onClick = { onOpenLink(AboutLinks.DEVELOPER) },
                )
                EwmListRow(
                    title = stringResource(Res.string.about_credit_designer),
                    icon = EwmIcons.Designer,
                    value = EwmListRowValue.Text(CreditDesignerName),
                    trailing = EwmListRowTrailing.External,
                    onClick = { onOpenLink(AboutLinks.DESIGNER) },
                )
            }
        }
    }
}
