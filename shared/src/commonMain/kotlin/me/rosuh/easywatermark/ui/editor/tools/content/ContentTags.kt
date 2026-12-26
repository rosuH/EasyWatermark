package me.rosuh.easywatermark.ui.editor.tools.content

/**
 * Test tags of the text and template nodes, the same strings the old text option and template sheet
 * carried: the iOS XCUITests, the Maestro journeys in `e2e/flows/` and `docs/testmap/map.yaml` name them.
 */
const val TEMPLATE_LIST_SHEET_TAG = "templateListSheet"
const val TEMPLATE_ADD_BUTTON_TAG = "templateAddButton"
const val TEMPLATE_EDIT_FIELD_TAG = "templateEditField"
const val TEMPLATE_EDIT_CONFIRM_BUTTON_TAG = "templateEditConfirm"
const val TEMPLATE_USE_CONFIRM_BUTTON_TAG = "templateUseConfirm"
const val TEMPLATE_DELETE_CONFIRM_BUTTON_TAG = "templateDeleteConfirm"

fun templateRowTag(id: Int): String = "templateRow-$id"
fun templateEditButtonTag(id: Int): String = "templateEditButton-$id"
fun templateDeleteButtonTag(id: Int): String = "templateDeleteButton-$id"

const val TEXT_CONTENT_ROW_TAG = "watermarkTextContent"
const val TEXT_CONTENT_EDIT_FIELD_TAG = "watermarkTextEditField"
const val TEXT_CONTENT_TEMPLATE_ICON_TAG = "watermarkTextTemplateIcon"
