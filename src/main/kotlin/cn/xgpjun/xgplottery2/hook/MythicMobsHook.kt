package cn.xgpjun.xgplottery2.hook

import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.Optional
import java.util.logging.Logger

internal object MythicMobsHook {
    private class Binding(
        val plugin: Plugin,
        val manager: Any,
        val find: Method,
        val create: Method
    )

    private var binding: Binding? = null
    private lateinit var log: Logger

    // Rebind on XgpLottery reload. No Mythic classes are linked at compile time.
    fun bind(plugin: Plugin?, logger: Logger): Boolean {
        binding = null
        log = logger
        if (plugin == null || !plugin.isEnabled) return false

        val version = plugin.description.version
        val family = when (version.substringBefore('.').toIntOrNull()) {
            4 -> "4.x"
            5 -> "5.x"
            else -> "unknown"
        }
        binding = checked("MythicMobs $version") {
            val manager = checkNotNull(plugin.javaClass.getMethod("getItemManager").invoke(plugin)) {
                "ItemManager is not ready"
            }
            // Inspect the concrete manager. The 5.x interface omits getItemStack.
            val find = manager.javaClass.getMethod("getItem", String::class.java)
            val create = manager.javaClass.getMethod("getItemStack", String::class.java)
            check(find.returnType == Optional::class.java &&
                ItemStack::class.java.isAssignableFrom(create.returnType)) {
                "Unsupported MythicMobs item API"
            }
            Binding(plugin, manager, find, create)
        }
        if (binding != null) log.info("MythicMobs $version ($family) item API ready")
        return binding != null
    }

    fun item(id: String?, path: String): ItemStack? = checked("$path (mm=$id)") {
        val api = checkNotNull(binding) { "MythicMobs item API unavailable" }
        check(api.plugin.isEnabled) { "MythicMobs disabled" }
        require(!id.isNullOrBlank()) { "Empty MythicMobs item ID" }
        // Both versions can fall back to a vanilla material for unknown IDs.
        val item = api.find.invoke(api.manager, id) as Optional<*>
        check(item.isPresent) { "Unknown MythicMobs item" }
        checkNotNull(api.create.invoke(api.manager, id) as? ItemStack) {
            "Could not generate MythicMobs item"
        }.clone()
    }

    private inline fun <T> checked(context: String, action: () -> T): T? {
        val failure = try {
            return action()
        } catch (e: InvocationTargetException) {
            val cause = e.targetException
            if (cause is Error && cause !is LinkageError) throw cause
            cause
        } catch (e: Exception) {
            e
        } catch (e: LinkageError) {
            e
        }
        log.warning("$context - $failure")
        return null
    }
}
