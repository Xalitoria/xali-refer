import net.xalitoria.refer.XaliReferApi
import net.xalitoria.refer.event.ReferEvent
import org.bukkit.event.HandlerList
import java.io.File
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Ensures `refer/api` exposes only JDK, Bukkit, and `net.xalitoria.refer` types so plugins with their own
 * Kotlin runtime never hit a LinkageError, and validates that every Bukkit event satisfies Bukkit & ConditionalEvents reflection requirements.
 */
class AddonSurface {
    private val root: File = File(XaliReferApi::class.java.protectionDomain.codeSource.location.toURI())

    private val classes: List<Class<*>> = File(root, "net/xalitoria/refer").walkTopDown()
        .filter { it.extension == "class" }
        .map { Class.forName(it.relativeTo(root).invariantSeparatorsPath.removeSuffix(".class").replace('/', '.')) }
        .toList()

    private fun foreign(type: Class<*>): Boolean {
        var element = type
        while (element.isArray) element = element.componentType
        return element.name.startsWith("kotlin.") || element.name.startsWith("kotlinx.")
    }

    @Test
    fun `no Kotlin type in any signature`() {
        assertTrue(classes.size >= 11, "expected API, model, and event classes to be discovered")
        val found = buildList {
            for (type in classes) {
                for (method in type.declaredMethods) {
                    if (!Modifier.isPublic(method.modifiers) && !Modifier.isProtected(method.modifiers)) continue
                    if (method.isSynthetic && method.name.startsWith("access\$")) continue
                    if (foreign(method.returnType) || method.parameterTypes.any(::foreign)) add("${type.name}.${method.name}")
                }
                for (constructor in type.declaredConstructors) {
                    if (!Modifier.isPublic(constructor.modifiers) && !Modifier.isProtected(constructor.modifiers)) continue
                    if (type.name.endsWith("\$Companion")) continue
                    if (constructor.parameterTypes.any(::foreign)) add("${type.name}.<init>")
                }
                for (field in type.declaredFields) {
                    if (!Modifier.isPublic(field.modifiers) && !Modifier.isProtected(field.modifiers)) continue
                    if (foreign(field.type)) add("${type.name}.${field.name}")
                }
                if (type.superclass?.let(::foreign) == true || type.interfaces.any(::foreign)) add("${type.name} extends a Kotlin type")
            }
        }
        assertEquals(emptyList(), found)
    }

    @Test
    fun `no default implementations of interface methods`() {
        assertEquals(emptyList(), classes.filter { it.name.endsWith("\$DefaultImpls") }.map { it.name })
    }

    @Test
    fun `every concrete event exposes static handler list and get player for ConditionalEvents`() {
        val events = classes.filter {
            ReferEvent::class.java.isAssignableFrom(it) && !Modifier.isAbstract(it.modifiers) && !it.name.contains('$')
        }
        assertEquals(7, events.size, "expected 7 concrete referral events")
        for (eventClass in events) {
            val getHandlerList = eventClass.getMethod("getHandlerList")
            assertTrue(Modifier.isStatic(getHandlerList.modifiers), "${eventClass.simpleName}.getHandlerList must be static")
            assertIs<HandlerList>(getHandlerList.invoke(null))
            assertNotNull(eventClass.getMethod("getPlayer"), "${eventClass.simpleName}.getPlayer must exist for ConditionalEvents")
            assertNotNull(eventClass.getMethod("getPlayerUuid"), "${eventClass.simpleName}.getPlayerUuid must exist")
            assertNotNull(eventClass.getMethod("getPlayerName"), "${eventClass.simpleName}.getPlayerName must exist")
        }
    }
}
