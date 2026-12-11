import com.freberg.discorddeputy.api.ApiClient
import com.freberg.discorddeputy.api.DiscordNotification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.dv8tion.jda.api.EmbedBuilder
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.JDABuilder
import net.dv8tion.jda.api.entities.MessageEmbed
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.events.session.ReadyEvent
import net.dv8tion.jda.api.hooks.ListenerAdapter
import net.dv8tion.jda.api.interactions.commands.OptionType
import net.dv8tion.jda.api.interactions.commands.build.CommandData
import net.dv8tion.jda.api.interactions.commands.build.Commands
import net.dv8tion.jda.api.interactions.commands.build.OptionData
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.awt.Color
import java.time.Instant

val LOGGER: Logger = LoggerFactory.getLogger("DiscordDeputy")
private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private lateinit var apiClient: ApiClient

fun main() {
    val token = System.getenv("DISCORD_TOKEN") ?: error("DISCORD_TOKEN environment variable is required")
    val apiUrl = System.getenv("API_URL") ?: error("API_URL environment variable is required")
    apiClient = ApiClient(apiUrl)

    val jda = JDABuilder.createLight(token, emptyList())
        .addEventListeners(BotEventListener())
        .build()
        .awaitReady()

    val commands = createCommands()
    LOGGER.info("Registering {} commands...", commands.size)
    registerCommands(jda, commands)
}

fun registerCommands(jda: JDA, commands: List<CommandData>) {
    jda.updateCommands()
        .addCommands(commands)
        .queue(
            { registered -> registered.forEach { LOGGER.info("Registered command \"{}\"", it.name) } },
            { error -> LOGGER.error("Failed to register global commands", error) }
        )
}

fun createCommands(): List<CommandData> = listOf(
    Commands.slash("offers", "lists offers").addOptions(
        OptionData(OptionType.STRING, "type", "current or upcoming offers", false)
            .addChoice("current", "current")
            .addChoice("upcoming", "upcoming")
    ),
    Commands.slash("news", "lists news")
)

class BotEventListener : ListenerAdapter() {
    override fun onReady(event: ReadyEvent) {
        LOGGER.info("Logged in as {}", event.jda.selfUser.name)
    }

    override fun onSlashCommandInteraction(event: SlashCommandInteractionEvent) {
        event.deferReply(true).queue(
            { serviceScope.launch { handle(event) } },
            { error -> LOGGER.error("Failed to defer reply for command \"{}\"", event.name, error) }
        )
    }
}

suspend fun handle(event: SlashCommandInteractionEvent) {
    when (event.name) {
        "offers" -> {
            val isUpcoming = event.getOption("type")?.asString == "upcoming"
            responseUsingApi(event) {
                if (isUpcoming) apiClient.upcomingOffers() else apiClient.currentOffers()
            }
        }

        "news" -> responseUsingApi(event) { apiClient.latestNews() }
        else -> {
            LOGGER.warn("Unknown command \"{}\"", event.name)
            event.hook.sendMessage("Unknown command.").queue()
        }
    }
}

suspend fun responseUsingApi(event: SlashCommandInteractionEvent, apiCall: suspend () -> List<DiscordNotification>) {
    try {
        sendNotificationsFollowup(event, apiCall())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        LOGGER.error("API call failed", e)
        event.hook.sendMessage("An error occurred while fetching data.").queue()
    }
}

fun sendNotificationsFollowup(event: SlashCommandInteractionEvent, notifications: List<DiscordNotification>) {
    when (notifications.size) {
        0 -> event.hook.sendMessage("No results matching query")
        1 -> event.hook.sendMessageEmbeds(toSingletonResponse(notifications.first()))
        else -> event.hook.sendMessageEmbeds(toListResponse(notifications))
    }.queue()
}

fun toSingletonResponse(notification: DiscordNotification): MessageEmbed {
    val builder = EmbedBuilder()
        .setTitle(notification.title)
        .setTimestamp(Instant.now())
        .setColor(Color.BLACK)

    val header = notification.descriptionHeader
    if (header != null) {
        builder.addField(header, notification.description, false)
    } else {
        builder.setDescription(notification.description)
    }

    notification.url?.takeIf { it.isNotBlank() }?.let(builder::setUrl)
    notification.imageUrl?.takeIf { it.isNotBlank() }?.let(builder::setImage)
    return builder.build()
}

fun toListResponse(notifications: List<DiscordNotification>): MessageEmbed =
    EmbedBuilder()
        .setTitle("${notifications.size} Matches!")
        .setTimestamp(Instant.now())
        .setColor(Color.BLACK)
        .apply {
            notifications.forEach { n ->
                addField(n.descriptionHeader ?: n.title, n.description, false)
            }
        }
        .build()