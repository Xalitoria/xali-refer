package mc.xalitoria.refer.paper.data.constants

/** Permission node constants for XaliRefer player and administrator commands. */
object Permissions {
    /** `/refer`, `/refer info`, `ip`, `top`, `list`, and `menu`. */
    const val USE = "xalirefer.use"

    const val ADMIN = "xalirefer.admin"

    /** `/refer admin log`: the addresses players joined from. */
    const val LOG = "xalirefer.log"

    /** `/refer admin log remove` and `restore`: take a referral out of the count, and put it back. */
    const val REVIEW = "xalirefer.review"

    /** Lets staff see vanished players in `/refer admin online`, stats, menus, and tab completions. */
    const val VANISH_BYPASS = "xalirefer.vanish.bypass"
}
