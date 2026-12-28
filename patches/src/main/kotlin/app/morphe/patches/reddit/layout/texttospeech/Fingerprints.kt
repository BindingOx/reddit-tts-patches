/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.reddit.layout.texttospeech

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.InstructionLocation.MatchBeforeWithin
import app.morphe.patcher.checkCast
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.newInstance
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import app.morphe.patches.reddit.layout.collapseall.IconToStringFingerprint
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

/**
 * State of the comment header. The matched String field is the comment id.
 * toString appends the boolean values with a helper that takes the next field's
 * first boolean first, so the value after ", isCollapsed=" is the matched
 * boolean field after ", isPotentialSpamCollapsed=", which is if the comment is collapsed.
 */
internal object HeaderStateToStringFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = listOf(),
    filters = listOf(
        string("CommentHeaderViewState(commentIdWithKind="),
        fieldAccess(
            opcode = Opcode.IGET_OBJECT,
            definingClass = "this",
            type = "Ljava/lang/String;",
            location = MatchAfterWithin(2)
        ),
        string(", isPotentialSpamCollapsed=", location = MatchAfterWithin(200)),
        fieldAccess(
            opcode = Opcode.IGET_BOOLEAN,
            definingClass = "this",
            location = MatchAfterWithin(4)
        )
    )
)

/**
 * Metadata of a post shown in its header. The matched String field is the kind and id
 * of the post (t3_...). toString passes the values to a helper in the order they are
 * appended, so the field after ", linkIdWithKind=" is the matched field.
 */
internal object PostMetadataToStringFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = listOf(),
    filters = listOf(
        string("PostUnitMetadata(author="),
        string(", linkIdWithKind=", location = MatchAfterWithin(300)),
        fieldAccess(
            opcode = Opcode.IGET_OBJECT,
            definingClass = "this",
            type = "Ljava/lang/String;",
            location = MatchAfterWithin(5)
        )
    )
)

/**
 * State of a post shown in the post detail page. The two matched Object fields are
 * the metadata and the content of the post.
 */
internal object PostUnitViewStateToStringFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = listOf(),
    filters = listOf(
        string("PostUnitViewState(metadata="),
        fieldAccess(
            opcode = Opcode.IGET_OBJECT,
            definingClass = "this",
            location = MatchAfterWithin(5)
        ),
        string(", content=", location = MatchAfterWithin(200)),
        fieldAccess(
            opcode = Opcode.IGET_OBJECT,
            definingClass = "this",
            location = MatchAfterWithin(5)
        )
    )
)

/**
 * Constructor of [PostUnitViewStateToStringFingerprint]. The matched instructions are
 * not used; the constructor is patched before its return.
 */
internal object PostUnitViewStateConstructorFingerprint : Fingerprint(
    classFingerprint = PostUnitViewStateToStringFingerprint,
    name = "<init>",
    returnType = "V",
    parameters = List(19) { "L" } + listOf("Z", "Z", "Z")
)

/**
 * Composable that draws the content of a post.
 *
 * Matched instructions:
 * 0: "post_content"
 * 1: content slot invocation (its registers are the slot, the modifier state, the composer and the changed value)
 * 2: read of the content from the layout state
 * 3: read of the boolean flag from the layout state
 * 4: check if the post has body text
 * 5: branch taken only if the post has body text
 */
internal object PostContentFingerprint : Fingerprint(
    name = "invoke",
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;", "Ljava/lang/Object;"),
    filters = listOf(
        string("post_content"),
        methodCall(
            opcode = Opcode.INVOKE_VIRTUAL,
            definingClass = "Landroidx/compose/runtime/internal/a;",
            name = "invoke",
            parameters = listOf("Ljava/lang/Object;", "Ljava/lang/Object;", "Ljava/lang/Object;"),
            returnType = "Ljava/lang/Object;",
            location = MatchAfterWithin(60)
        ),
        fieldAccess(
            opcode = Opcode.IGET_OBJECT,
            location = MatchAfterWithin(5)
        ),
        fieldAccess(
            opcode = Opcode.IGET_BOOLEAN,
            location = MatchAfterWithin(2)
        ),
        methodCall(
            opcode = Opcode.INVOKE_STATIC,
            parameters = listOf("L", "Z"),
            returnType = "Z",
            location = MatchAfterWithin(5)
        ),
        opcode(
            Opcode.IF_EQZ,
            location = MatchAfterWithin(3)
        )
    )
)

/**
 * Padding helper with four float values (start, top, end, bottom).
 */
internal class Padding4HelperFingerprint(definingClass: String) : Fingerprint(
    definingClass = definingClass,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    returnType = "L",
    parameters = listOf("L", "F", "F", "F", "F"),
    filters = listOf(
        methodCall(
            opcodes = listOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE),
            name = "<init>",
            parameters = listOf("F", "F", "F", "F", "Lkotlin/jvm/functions/Function1;"),
            returnType = "V"
        ),
        methodCall(
            opcode = Opcode.INVOKE_INTERFACE,
            parameters = listOf("L"),
            returnType = "L"
        )
    )
)

/**
 * Finds the palette in the colors of the comment header composable.
 *
 * Matched instructions:
 * 0: "comment_author"
 * 1: static field of the color composition local
 * 2: color local getter
 * 3: neutral palette field of the colors object
 */
internal object CommentHeaderColorsFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf(
        "L",
        "L",
        "L",
        "L",
        "Lkotlin/jvm/functions/Function1;",
        "L",
        "I",
        "I"
    ),
    filters = listOf(
        string("comment_author"),
        fieldAccess(opcode = Opcode.SGET_OBJECT),
        methodCall(
            opcode = Opcode.INVOKE_VIRTUAL,
            parameters = listOf("Landroidx/compose/runtime/i;"),
            returnType = "Ljava/lang/Object;",
            location = MatchAfterWithin(3)
        ),
        fieldAccess(
            opcode = Opcode.IGET_OBJECT,
            type = { NeutralContentWeakGetterFingerprint.classDef.type },
            location = MatchAfterWithin(5)
        )
    )
)

/**
 * Matches the getter called last while building the neutral colors string.
 * The value appended after ", contentWeak=" is the caller's last string, built from
 * this getter's value, so it is the weak content color.
 *
 * Matched instructions:
 * 0: "Neutral(background="
 * 1: getter returning the weak content color
 */
internal object NeutralContentWeakGetterFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = listOf(),
    filters = listOf(
        string("Neutral(background="),
        methodCall(
            definingClass = "this",
            opcodes = listOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE),
            parameters = listOf(),
            returnType = "J",
            location = MatchBeforeWithin(30)
        )
    )
)

/**
 * Composable that draws the header of a comment.
 *
 * Matched instructions:
 * 0: "user_information_header"
 * 1: first Modifier materialize call (row)
 * 2: second Modifier materialize call (column)
 * 3: "comment_author"
 * 4: Modifier.clickable helper
 * 5: literal 12f
 * 6: size helper
 * 7: "cake_day_indicator"
 * 8: static Icon field
 * 9: Icon composable
 * 10: padding helper
 * 11: layout weight constructor
 * 12: status indicator composable
 * 13: endReplaceGroup(false)
 * 14: end node(true)
 */
internal object CommentHeaderFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf(
        "L",
        "L",
        "L",
        "L",
        "Lkotlin/jvm/functions/Function1;",
        "L",
        "I",
        "I"
    ),
    filters = listOf(
        string("user_information_header"),
        methodCall(
            opcode = Opcode.INVOKE_STATIC,
            definingClass = "Landroidx/compose/ui/b;",
            parameters = listOf("L", "L"),
            returnType = "L",
            location = MatchAfterWithin(100)
        ),
        methodCall(
            opcode = Opcode.INVOKE_STATIC,
            definingClass = "Landroidx/compose/ui/b;",
            parameters = listOf("L", "L"),
            returnType = "L",
            location = MatchAfterWithin(300)
        ),
        string("comment_author", location = MatchAfterWithin(60)),
        methodCall(
            parameters = listOf(
                "L",
                "Z",
                "Ljava/lang/String;",
                "L",
                "Lkotlin/jvm/functions/Function0;",
                "I"
            ),
            returnType = "L",
            location = MatchAfterWithin(500)
        ),
        literal(12f, location = MatchAfterWithin(1000)),
        methodCall(
            opcode = Opcode.INVOKE_STATIC,
            parameters = listOf("L", "F"),
            returnType = "L",
            location = MatchAfterWithin(3)
        ),
        string("cake_day_indicator", location = MatchAfterWithin(40)),
        fieldAccess(
            opcode = Opcode.SGET_OBJECT,
            type = { IconToStringFingerprint.classDef.type },
            location = MatchAfterWithin(100)
        ),
        methodCall(
            parameters = listOf(
                "L",
                "Ljava/lang/String;",
                "L",
                "J",
                "Z",
                "L",
                "I",
                "I"
            ),
            returnType = "V",
            location = MatchAfterWithin(100)
        ),
        methodCall(
            opcode = Opcode.INVOKE_STATIC,
            parameters = listOf("L", "F"),
            returnType = "L",
            location = MatchAfterWithin(30)
        ),
        methodCall(
            opcode = Opcode.INVOKE_DIRECT,
            name = "<init>",
            parameters = listOf("F", "Z"),
            returnType = "V",
            location = MatchAfterWithin(1500)
        ),
        methodCall(
            opcode = Opcode.INVOKE_STATIC,
            parameters = listOf("L", "L", "Lkotlin/jvm/functions/Function0;", "L", "I"),
            returnType = "V",
            location = MatchAfterWithin(150)
        ),
        methodCall(
            opcode = Opcode.INVOKE_VIRTUAL,
            parameters = listOf("Z"),
            returnType = "V",
            location = MatchAfterWithin(5)
        ),
        methodCall(
            opcode = Opcode.INVOKE_VIRTUAL,
            parameters = listOf("Z"),
            returnType = "V",
            location = MatchAfterWithin(5)
        )
    )
)

private const val COMPOSER_BOX_LAMBDA_CLASS =
    $$"Lcom/reddit/comments/elements/composer/CommentComposerElement$create$2$1$1;"
private const val SCROLL_TARGET_VIEW_MODEL_CLASS =
    "Lcom/reddit/comments/elements/scrolltarget/ScrollTargetViewModel;"
private const val SCROLL_TO_COMMENT_ID_REQUEST_CLASS =
    $$"Lcom/reddit/comments/elements/scrolltarget/request/ScrollToTargetRequester$requestScrollToCommentId$1;"
private const val SCROLL_TO_TOP_REQUEST_CLASS =
    $$"Lcom/reddit/comments/elements/scrolltarget/request/ScrollToTargetRequester$requestScrollToTop$1;"

/**
 * Draws the comment composer box at the bottom of the post page.
 */
internal object CommentComposerBoxFingerprint : Fingerprint(
    name = "invoke",
    returnType = "Ljava/lang/Object;",
    parameters = listOf(
        "Ljava/lang/Object;",
        "Ljava/lang/Object;",
        "Ljava/lang/Object;",
        "Ljava/lang/Object;"
    ),
    filters = listOf(
        newInstance(COMPOSER_BOX_LAMBDA_CLASS),
        methodCall(
            parameters = listOf("L", "L", "L", "L", "L", "I"),
            returnType = "V",
            location = MatchAfterWithin(30)
        )
    )
)

/**
 * Draws the "Join the conversation" box of the regular post page.
 */
internal object CommentComposerDockFingerprint : Fingerprint(
    definingClass = "Lcom/reddit/comments/presentation/composables/",
    returnType = "V",
    parameters = listOf("Lcom/reddit/reply/composer/CommentComposerParams;", "L", "L", "L", "L", "I")
)

/**
 * Requests scrolling to a comment id. The matched class is the scroll requester.
 */
internal object ScrollToCommentIdRequestFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("L", "Ljava/lang/String;"),
    filters = listOf(newInstance(SCROLL_TO_COMMENT_ID_REQUEST_CLASS))
)

/**
 * Requests scrolling to the top, keeping comments.
 */
internal object ScrollToTopRequestFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("L"),
    filters = listOf(newInstance(SCROLL_TO_TOP_REQUEST_CLASS))
)

/**
 * Constructor of the requests class. The first Object parameter is the comment tree.
 */
internal object ScrollRequesterConstructorFingerprint : Fingerprint(
    classFingerprint = ScrollToCommentIdRequestFingerprint,
    name = "<init>",
    returnType = "V",
    parameters = List(7) { "L" }
)

/**
 * Turns scroll requests into list scroll targets.
 */
internal object ScrollTargetViewModelStateFingerprint : Fingerprint(
    definingClass = SCROLL_TARGET_VIEW_MODEL_CLASS,
    returnType = "Ljava/lang/Object;",
    parameters = listOf("L")
)

/**
 * Scrolls a lazy list to a scroll target. The matched boolean field belongs to the
 * scroll state class.
 */
internal object ScrollTargetElementInvokeSuspendFingerprint : Fingerprint(
    definingClass = "Lcom/reddit/comments/elements/scrolltarget/ScrollTargetElement\$create\$2\$1\$1;",
    name = "invokeSuspend",
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;"),
    filters = listOf(
        fieldAccess(opcode = Opcode.IGET_OBJECT, definingClass = "this"),
        opcode(Opcode.INSTANCE_OF, location = MatchAfterWithin(1)),
        opcode(Opcode.IF_EQZ, location = MatchAfterWithin(1)),
        opcode(Opcode.MOVE_OBJECT, location = MatchAfterWithin(1)),
        opcode(Opcode.CHECK_CAST, location = MatchAfterWithin(1)),
        fieldAccess(opcode = Opcode.IGET_BOOLEAN, location = MatchAfterWithin(1)),
        opcode(Opcode.CONST_4, location = MatchAfterWithin(1))
    )
)

/**
 * Creates the view state for a scroll target.
 */
internal class ScrollTargetStateInvokeFingerprint(
    private val scrollStateType: String
) : Fingerprint(
    name = "invoke",
    returnType = "Ljava/lang/Object;",
    parameters = listOf(
        "Ljava/lang/Object;",
        "Ljava/lang/Object;",
        "Ljava/lang/Object;"
    ),
    filters = listOf(
        checkCast(SCROLL_TARGET_VIEW_MODEL_CLASS),
        newInstance(scrollStateType, location = MatchAfterWithin(60))
    )
)

/**
 * Draws every paragraph of a post or comment as an annotated string.
 */
internal object TextContentDrawFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf(
        "L",
        "Lkotlin/jvm/functions/Function1;",
        "L",
        "L",
        "Z",
        "L",
        "Lkotlin/jvm/functions/Function1;",
        "L",
        "L",
        "I",
        "I"
    ),
    filters = listOf(
        string("LinkTag"),
        string("InlineCodeTag", location = MatchAfterWithin(4000)),
        string("UnrevealedSpoilerTag", location = MatchAfterWithin(4000)),
        string("InlineTextClickTag", location = MatchAfterWithin(4000))
    )
)

/**
 * State of the body of a comment. The last matched Object field is richTextElements.
 */
internal object CommentBodyStateToStringFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = listOf(),
    filters = listOf(
        string("CommentBodyViewState(body="),
        string(", richTextElements=", location = MatchAfterWithin(200)),
        fieldAccess(
            opcode = Opcode.IGET_OBJECT,
            definingClass = "this",
            location = MatchAfterWithin(5)
        )
    )
)

/**
 * Maps a comment to its body state, which holds its rich text elements.
 */
internal object CommentBodyMapperFingerprint : Fingerprint(
    parameters = listOf(
        "Lcom/reddit/domain/model/Comment;",
        "Z",
        "Z",
        "L",
        "Ljava/util/List;",
        "Z"
    ),
    returnType = "L",
    filters = listOf(
        newInstance(type = { CommentBodyStateToStringFingerprint.classDef.type })
    )
)

/**
 * Detaches the post detail screen when it is closed or covered.
 */
internal object AdaptivePdpScreenDetachFingerprint : Fingerprint(
    definingClass = "Lcom/reddit/postdetail/adaptive/AdaptivePdpScreen;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("Landroid/view/View;"),
    filters = listOf(string("postDetailHeartbeatManager"))
)
