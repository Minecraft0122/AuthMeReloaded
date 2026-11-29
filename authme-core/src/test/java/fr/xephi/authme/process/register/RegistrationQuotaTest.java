package fr.xephi.authme.process.register;

import ch.jalu.configme.properties.Property;
import ch.jalu.injector.factory.SingletonStore;
import fr.xephi.authme.TestHelper;
import fr.xephi.authme.data.auth.ClientType;
import fr.xephi.authme.data.auth.PlayerAuth;
import fr.xephi.authme.data.auth.PlayerCache;
import fr.xephi.authme.datasource.DataSource;
import fr.xephi.authme.events.AuthMeAsyncPreRegisterEvent;
import fr.xephi.authme.message.MessageKey;
import fr.xephi.authme.process.register.executors.PasswordRegisterParams;
import fr.xephi.authme.process.register.executors.RegistrationExecutor;
import fr.xephi.authme.process.register.executors.RegistrationMethod;
import fr.xephi.authme.service.BukkitService;
import fr.xephi.authme.service.CommonService;
import fr.xephi.authme.service.FloodgateService;
import fr.xephi.authme.settings.properties.RestrictionSettings;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static fr.xephi.authme.permission.PlayerStatePermission.ALLOW_MULTIPLE_ACCOUNTS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Uses a shared in-memory store to exercise the real registration flow and concurrent quota checks. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RegistrationQuotaTest {
    private static final String IP = "203.0.113.7";

    @InjectMocks
    private AsyncRegister registration;
    @Mock
    private DataSource database;
    @Mock
    private PlayerCache playerCache;
    @Mock
    private BukkitService bukkitService;
    @Mock
    private CommonService service;
    @Mock
    private FloodgateService floodgateService;
    @Mock
    private SingletonStore<RegistrationExecutor> executors;
    @Mock
    private RegistrationExecutor<PasswordRegisterParams> executor;

    private final Map<String, PlayerAuth> accounts = new ConcurrentHashMap<>();
    private final Map<Player, ClientType> clients = new ConcurrentHashMap<>();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        when(service.getProperty(any())).thenAnswer(inv -> ((Property<?>) inv.getArgument(0)).getDefaultValue());
        when(bukkitService.createAndCallEvent(any(Function.class)))
            .thenAnswer(inv -> ((Function<Boolean, AuthMeAsyncPreRegisterEvent>) inv.getArgument(0)).apply(true));
        when(database.isAuthAvailable(anyString())).thenAnswer(inv -> accounts.containsKey(inv.getArgument(0)));
        when(database.getRegistrationAccountsByIp(IP)).thenAnswer(inv -> new ArrayList<>(accounts.keySet()));
        when(database.getAuth(anyString())).thenAnswer(inv -> accounts.get(inv.getArgument(0)));
        when(database.saveAuth(any())).thenAnswer(inv -> {
            PlayerAuth auth = inv.getArgument(0);
            return accounts.putIfAbsent(auth.getNickname(), auth) == null;
        });
        when(floodgateService.isAvailable()).thenReturn(true);
        when(floodgateService.getClientType(any())).thenAnswer(inv -> clients.get(inv.getArgument(0)));
        when(floodgateService.getStoredClientType(any())).thenAnswer(inv -> {
            PlayerAuth auth = inv.getArgument(0);
            return auth == null ? ClientType.UNKNOWN : auth.getClientType();
        });
        doAnswer(inv -> {
            PlayerAuth auth = inv.getArgument(0);
            auth.setClientType(clients.get(inv.getArgument(1)));
            return null;
        }).when(floodgateService).recordClientType(any(), any());
        when(executors.getSingleton(any(Class.class))).thenReturn(executor);
        when(executor.isRegistrationAdmitted(any())).thenReturn(true);
        when(executor.buildPlayerAuth(any())).thenAnswer(inv -> {
            PasswordRegisterParams params = inv.getArgument(0);
            return PlayerAuth.builder().name(params.getPlayer().getName()).registrationIp(IP).build();
        });
    }

    @ParameterizedTest
    @EnumSource(value = ClientType.class, names = {"JAVA", "BEDROCK"})
    void shouldAllowOneAccountOfEachEditionInEitherOrder(ClientType first) {
        register(player("first", first));
        register(player("second", first == ClientType.JAVA ? ClientType.BEDROCK : ClientType.JAVA));
        assertEquals(2, accounts.size());
        assertEquals(first, accounts.get("first").getClientType());
    }

    @ParameterizedTest
    @EnumSource(value = ClientType.class, names = {"JAVA", "BEDROCK"})
    void shouldRejectSecondAccountOfSameEditionEvenWhenFirstIsOffline(ClientType type) {
        register(player("first", type));
        Player second = player("second", type);
        register(second);
        assertEquals(1, accounts.size());
        verify(service).send(second, MessageKey.MAX_REGISTER_EXCEEDED, "1", "1", "first");
    }

    @ParameterizedTest
    @EnumSource(value = ClientType.class, names = {"JAVA", "BEDROCK"})
    void shouldCountUnclassifiedLegacyAccountsAgainstBothEditions(ClientType type) {
        accounts.put("legacy", PlayerAuth.builder().name("legacy").build());
        register(player("newplayer", type));
        assertFalse(accounts.containsKey("newplayer"));
    }

    @Test
    void shouldKeepSharedLimitWithoutFloodgate() {
        when(floodgateService.isAvailable()).thenReturn(false);
        register(player("java", ClientType.JAVA));
        register(player("bedrock", ClientType.BEDROCK));
        assertEquals(1, accounts.size());
    }

    @Test
    void shouldKeepSharedLimitWhenSplittingIsDisabled() {
        when(service.getProperty(RestrictionSettings.SEPARATE_FLOODGATE_REGISTRATION_LIMITS)).thenReturn(false);
        register(player("java", ClientType.JAVA));
        register(player("bedrock", ClientType.BEDROCK));
        assertEquals(1, accounts.size());
    }

    @Test
    void shouldHonorConfiguredLimitForEachEdition() {
        when(service.getProperty(RestrictionSettings.MAX_REGISTRATION_PER_IP)).thenReturn(2);
        for (ClientType type : List.of(ClientType.JAVA, ClientType.BEDROCK)) {
            for (int i = 0; i < 3; i++) {
                register(player(type.name().toLowerCase() + i, type));
            }
        }
        assertEquals(4, accounts.size());
    }

    @Test
    void shouldKeepUnlimitedSetting() {
        when(service.getProperty(RestrictionSettings.MAX_REGISTRATION_PER_IP)).thenReturn(0);
        register(player("first", ClientType.JAVA));
        register(player("second", ClientType.JAVA));
        assertEquals(2, accounts.size());
        verify(database, never()).getRegistrationAccountsByIp(anyString());
    }

    @Test
    void shouldKeepPermissionBypass() {
        register(player("first", ClientType.JAVA));
        Player second = player("second", ClientType.JAVA);
        when(service.hasPermission(second, ALLOW_MULTIPLE_ACCOUNTS)).thenReturn(true);
        register(second);
        assertEquals(2, accounts.size());
    }

    @Test
    void shouldKeepLoopbackBypass() {
        Player first = player("first", ClientType.JAVA);
        Player second = player("second", ClientType.JAVA);
        TestHelper.mockIpAddressToPlayer(first, "127.0.0.1");
        TestHelper.mockIpAddressToPlayer(second, "127.0.0.1");
        register(first);
        register(second);
        assertEquals(2, accounts.size());
    }

    @Test
    void shouldFailClosedWhenQuotaLookupFails() {
        when(database.getRegistrationAccountsByIp(IP)).thenReturn(null);
        Player player = player("first", ClientType.JAVA);
        register(player);
        assertTrue(accounts.isEmpty());
        verify(service).send(player, MessageKey.ERROR);
    }

    @Test
    void shouldNotRunSuccessCallbacksAfterPersistenceFails() {
        doReturn(false).when(database).saveAuth(any());
        Player player = player("first", ClientType.BEDROCK);
        register(player);
        assertTrue(accounts.isEmpty());
        verify(executor, never()).executePostPersistAction(any());
        verify(service).send(player, MessageKey.ERROR);
    }

    @Test
    void shouldAllowOnlyOneOfEachEditionDuringConcurrentRegistration() throws Exception {
        List<Player> players = List.of(player("java1", ClientType.JAVA), player("java2", ClientType.JAVA),
            player("bedrock1", ClientType.BEDROCK), player("bedrock2", ClientType.BEDROCK));
        CountDownLatch start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<?>> tasks = new ArrayList<>();
            for (Player player : players) {
                tasks.add(pool.submit(() -> {
                    start.await();
                    register(player);
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> task : tasks) {
                task.get(10, TimeUnit.SECONDS);
            }
            assertEquals(2, accounts.size());
            assertEquals(1, accounts.values().stream().filter(a -> a.getClientType() == ClientType.JAVA).count());
            assertEquals(1, accounts.values().stream().filter(a -> a.getClientType() == ClientType.BEDROCK).count());
        } finally {
            pool.shutdownNow();
        }
    }

    private Player player(String name, ClientType type) {
        Player player = mock(Player.class);
        when(player.getName()).thenReturn(name);
        TestHelper.mockIpAddressToPlayer(player, IP);
        clients.put(player, type);
        return player;
    }

    private void register(Player player) {
        registration.register(RegistrationMethod.PASSWORD_REGISTRATION, PasswordRegisterParams.of(player, "pass", null));
    }
}
