package mc.xalitoria.refer.paper.data.constants

object Permissions {
    /** `/refer info`, `ip`, `top` and `list`. */
    const val USE = "xalirefer.use"

    const val ADMIN = "xalirefer.admin"

    /** `/refer admin log`: the addresses players joined from. */
    const val LOG = "xalirefer.log"

    /** `/refer admin log remove` and `restore`: take a referral out of the count, and put it back. */
    const val REVIEW = "xalirefer.review"
}
