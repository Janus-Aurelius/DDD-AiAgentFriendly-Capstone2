package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.workers.CampaignAssetsLab;
import com.retail.pim.bootstrap.workers.CampaignBinaryLab;
import com.retail.pim.bootstrap.workers.CampaignBinaryLab.Kind;
import com.retail.pim.catalog.infrastructure.persistence.CampaignAssetStore.Pin;
import com.retail.pim.dam.application.services.CampaignPng;
import com.retail.pim.dam.application.services.PrivatePngObjects;
import com.retail.pim.dam.infrastructure.aws.LoopbackS3PngObjects;
import com.retail.pim.dam.infrastructure.persistence.CampaignBinaryStore;
import com.retail.pim.dam.infrastructure.persistence.CampaignBinaryStore.Identity;
import com.retail.pim.dam.infrastructure.persistence.CampaignBinaryStore.Phase;
import com.retail.pim.shared.exceptions.DomainException;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.CRC32;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;

import static com.retail.pim.bootstrap.ReviewedLocalizationLabIT.AUTHOR;
import static com.retail.pim.bootstrap.ReviewedLocalizationLabIT.CONSUMER;
import static com.retail.pim.bootstrap.ReviewedLocalizationLabIT.PUBLISHER;
import static com.retail.pim.bootstrap.ReviewedLocalizationLabIT.REVIEWER;
import static com.retail.pim.bootstrap.ReviewedLocalizationLabIT.token;
import static com.retail.pim.bootstrap.SyntheticDamCampaign.ASSETS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "PIM_DAM_S3_ENDPOINT", matches = ".+")
class CampaignBinaryLabIT {
    enum TerminalChange { FULL_LIFECYCLE, HOLD, RIGHTS_WITHDRAWAL }

    private static final Identity HERO = revision(0);
    private static final Identity SHORT_TERM = revision(1);
    private static final Identity HARBOR = revision(2);
    private static final Identity UNVERIFIED = revision(3);
    private static final Identity WITHDRAWN = new Identity(HERO.asset(), 2);
    private static final List<String> FIXTURES =
            List.of("orchard-hero", "orchard-short-term", "harbor-only", "unverified-detail");

    private final PrivatePngObjects objects = objects(System.getenv("PIM_DAM_S3_ENDPOINT"));
    private CampaignBinaryLab.Metadata readyHero;

    @Test
    void deliversExactLicensedCampaignPngAndRecoversInterruptedWork() throws Exception {
        new CampaignAssetsLabIT().verifyCampaign(this, TerminalChange.FULL_LIFECYCLE);
    }

    @Test
    void withholdsAlreadyVerifiedPrivateAssetAfterACommittedComplianceHold() throws Exception {
        new CampaignAssetsLabIT().verifyCampaign(this, TerminalChange.HOLD);
    }

    @Test
    void withholdsPreviouslyRetrievablePrivateAssetWhenRightsChangeDuringTheCampaign() throws Exception {
        new CampaignAssetsLabIT().verifyCampaign(this, TerminalChange.RIGHTS_WITHDRAWAL);
    }

    void beforeValidity(ApplicationContext app, CampaignAssetsLab campaign, Pin pin, Clock clock) throws Exception {
        var lab = lab(app, campaign, clock, objects);
        byte[] original = original(0);
        assertThat(original).hasSize(CampaignPng.MAX_BYTES);
        assertThatThrownBy(() -> lab.upload(token(REVIEWER), HERO, original)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> lab.upload(token(AUTHOR), HERO, new byte[CampaignPng.MAX_BYTES + 1]))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> lab.upload(token(AUTHOR), HERO, new byte[] {1, 2, 3}))
                .isInstanceOf(DomainException.class);
        byte[] malformed = fixture(0);
        malformed[malformed.length - 1] ^= 1;
        assertThatThrownBy(() -> lab.upload(token(AUTHOR), HERO, malformed)).isInstanceOf(DomainException.class);
        byte[] tooWide = fixture(0);
        ByteBuffer.wrap(tooWide).putInt(16, 1025).putInt(29, crc(tooWide, 12, 17));
        assertThatThrownBy(() -> lab.upload(token(AUTHOR), HERO, tooWide)).isInstanceOf(DomainException.class);
        assertThat(store(app).find(HERO)).isEmpty();

        var reservation = failAfterPut(app, lab, HERO, original);
        assertThat(lab.upload(token(AUTHOR), HERO, original).binaryId()).isEqualTo(reservation.id());
        assertThatThrownBy(() -> lab.upload(token(AUTHOR), HERO, fixture(1))).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> lab.process(token(AUTHOR), HERO)).isInstanceOf(AccessDeniedException.class);
        readyHero = lab.process(token(CONSUMER), HERO);
        assertThat(readyHero.phase()).isEqualTo(Phase.READY);
        assertThat(readyHero.specification()).isEqualTo(CampaignPng.SPECIFICATION);
        assertThat(readyHero.width()).isEqualTo(128);
        assertThat(readyHero.height()).isEqualTo(64);
        assertThat(lab.upload(token(AUTHOR), HERO, original)).isEqualTo(readyHero);
        assertThat(lab.process(token(CONSUMER), HERO)).isEqualTo(readyHero);

        var unavailable = lab(app, campaign, clock, objects("http://127.0.0.1:1"));
        assertThatThrownBy(() -> unavailable.upload(token(AUTHOR), SHORT_TERM, fixture(1)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(store(app).find(SHORT_TERM).orElseThrow().phase()).isEqualTo(Phase.RESERVED);
        lab.upload(token(AUTHOR), SHORT_TERM, fixture(1));
        assertThatThrownBy(() -> unavailable.process(token(CONSUMER), SHORT_TERM)).isInstanceOf(IllegalStateException.class);
        assertThat(store(app).find(SHORT_TERM).orElseThrow().phase()).isEqualTo(Phase.ORIGINAL_STORED);
        assertThat(lab.process(token(CONSUMER), SHORT_TERM).height()).isEqualTo(128);
        lab.upload(token(AUTHOR), HARBOR, fixture(2));
        assertThat(lab.process(token(CONSUMER), HARBOR).phase()).isEqualTo(Phase.READY);
        lab.upload(token(AUTHOR), UNVERIFIED, fixture(3));
        var interrupted = store(app).find(UNVERIFIED).orElseThrow();
        var staleClaim = store(app).claim(interrupted, OffsetDateTime.now(clock)).orElseThrow();
        assertThatThrownBy(() -> lab.process(token(CONSUMER), UNVERIFIED)).isInstanceOf(DomainException.class);
        // Simulate termination after storing the derivative and before finalizing its database row.
        var png = new CampaignPng();
        objects.put(staleClaim.renditionKey(), png.makeThumbnail(png.decode(fixture(3))).bytes());
        assertThat(lab.retrieve(token(PUBLISHER), pin.release(), HERO, Kind.THUMBNAIL)).isEmpty();
    }

    void duringValidity(ApplicationContext app, CampaignAssetsLab campaign, Pin pin, Clock clock) throws Exception {
        var lab = lab(app, campaign, clock, objects);
        assertThat(lab.retrieve(token(PUBLISHER), pin.release(), HERO, Kind.ORIGINAL).orElseThrow().png())
                .isEqualTo(original(0));
        var image = lab.retrieve(token(PUBLISHER), pin.release(), HERO, Kind.THUMBNAIL).orElseThrow();
        assertThat(image.metadata()).isEqualTo(readyHero);
        assertThat(image.metadata().renditionDigest())
                .isEqualTo("9f28eb2dd160966e18ceac10df618ffaeb30143269cd8bd1f9997c615f62f258");
        var png = new CampaignPng();
        var thumbnail = png.decode(image.png());
        assertThat(thumbnail.getWidth()).isEqualTo(128);
        assertThat(thumbnail.getHeight()).isEqualTo(64);
        assertThat(thumbnail.getRGB(64, 32)).isEqualTo(0xff175f2c);
        assertThat(thumbnail.getRGB(0, 0)).isEqualTo(0xfff1f2f3);
        assertThat(png.makeThumbnail(png.decode(fixture(0))).bytes()).isEqualTo(image.png());
        assertThat(lab.retrieve(token(PUBLISHER), UUID.randomUUID(), HERO, Kind.ORIGINAL)).isEmpty();
        assertThat(lab.retrieve(token(PUBLISHER), pin.release(), WITHDRAWN, Kind.ORIGINAL)).isEmpty();
        assertThatThrownBy(() -> lab.retrieve(token(REVIEWER), pin.release(), HERO, Kind.ORIGINAL))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> lab.retrieve(token(REVIEWER), pin.release(), new Identity(UUID.randomUUID(), 1), Kind.ORIGINAL))
                .isInstanceOf(AccessDeniedException.class);
        for (Identity excluded : List.of(SHORT_TERM, HARBOR, UNVERIFIED)) {
            assertThat(lab.retrieve(token(PUBLISHER), pin.release(), excluded, Kind.THUMBNAIL)).isEmpty();
        }

        var stored = store(app).find(HERO).orElseThrow();
        assertPrivateObject(stored.originalKey());
        objects.put(stored.renditionKey(), fixture(1));
        assertThat(lab.retrieve(token(PUBLISHER), pin.release(), HERO, Kind.THUMBNAIL)).isEmpty();
        objects.delete(stored.renditionKey());
        assertThat(lab.retrieve(token(PUBLISHER), pin.release(), HERO, Kind.THUMBNAIL)).isEmpty();
        objects.put(stored.renditionKey(), image.png());
    }

    void afterRestart(ApplicationContext app, CampaignAssetsLab campaign, Pin pin, Clock clock) {
        var lab = lab(app, campaign, clock, objects);
        var pending = store(app).find(UNVERIFIED).orElseThrow();
        byte[] beforeRestart = objects.get(pending.renditionKey());
        assertThat(lab.process(token(CONSUMER), UNVERIFIED).renditionId()).isEqualTo(pending.renditionId());
        assertThat(objects.get(pending.renditionKey())).isEqualTo(beforeRestart);
        assertThat(store(app).ready(pending, "0".repeat(64), 1, 1, 1, OffsetDateTime.now(clock))).isFalse();
        assertThat(lab.retrieve(token(PUBLISHER), pin.release(), UNVERIFIED, Kind.THUMBNAIL)).isEmpty();
        assertThat(lab.retrieve(token(PUBLISHER), pin.release(), HERO, Kind.THUMBNAIL).orElseThrow().metadata())
                .isEqualTo(readyHero);
    }

    void optionalExpired(ApplicationContext app, CampaignAssetsLab campaign, Pin pin, Clock clock) {
        var lab = lab(app, campaign, clock, objects);
        assertThat(lab.retrieve(token(PUBLISHER), pin.release(), SHORT_TERM, Kind.THUMBNAIL)).isEmpty();
        assertThat(lab.retrieve(token(PUBLISHER), pin.release(), HERO, Kind.THUMBNAIL)).isPresent();
    }

    void withheld(ApplicationContext app, CampaignAssetsLab campaign, Pin pin, Clock clock) {
        var lab = lab(app, campaign, clock, objects);
        assertThat(lab.retrieve(token(PUBLISHER), pin.release(), HERO, Kind.THUMBNAIL)).isEmpty();
    }

    void interruptCleanup(ApplicationContext app, CampaignAssetsLab campaign, Pin pin, Clock clock,
                          AtomicReference<Instant> at) throws IOException {
        var lab = lab(app, campaign, clock, objects);
        var incomplete = failAfterPut(app, lab, WITHDRAWN, fixture(0));
        assertThat(lab.cleanIncomplete(token(CONSUMER), WITHDRAWN)).isFalse();
        at.updateAndGet(time -> time.plusSeconds(61));
        var unavailable = lab(app, campaign, clock, objects("http://127.0.0.1:1"));
        assertThatThrownBy(() -> unavailable.cleanIncomplete(token(CONSUMER), WITHDRAWN))
                .isInstanceOf(IllegalStateException.class);
        assertThat(store(app).find(WITHDRAWN).orElseThrow().phase()).isEqualTo(Phase.ABANDONED);
        assertThat(lab.cleanIncomplete(token(CONSUMER), WITHDRAWN)).isTrue();
        assertThat(lab.cleanIncomplete(token(CONSUMER), WITHDRAWN)).isTrue();
        assertThatThrownBy(() -> objects.get(incomplete.originalKey())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> lab.upload(token(AUTHOR), WITHDRAWN, fixture(0))).isInstanceOf(DomainException.class);
        assertThat(lab.cleanIncomplete(token(CONSUMER), HERO)).isFalse();
        assertThat(objects.get(store(app).find(HERO).orElseThrow().originalKey())).isEqualTo(original(0));
    }

    private CampaignBinaryStore.Binary failAfterPut(ApplicationContext app, CampaignBinaryLab lab, Identity target, byte[] original) {
        var jdbc = app.getBean(JdbcTemplate.class);
        jdbc.execute("""
                CREATE FUNCTION dam.reject_original_commit() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'Synthetic failure after object write'; END; $$;
                CREATE TRIGGER reject_original_commit BEFORE UPDATE ON dam.campaign_binary FOR EACH ROW
                WHEN (OLD.phase = 'RESERVED' AND NEW.phase = 'ORIGINAL_STORED')
                EXECUTE FUNCTION dam.reject_original_commit()
                """);
        try {
            assertThatThrownBy(() -> lab.upload(token(AUTHOR), target, original)).isInstanceOf(DataAccessException.class);
        } finally {
            jdbc.execute("DROP TRIGGER reject_original_commit ON dam.campaign_binary; DROP FUNCTION dam.reject_original_commit()");
        }
        var incomplete = store(app).find(target).orElseThrow();
        assertThat(incomplete.phase()).isEqualTo(Phase.RESERVED);
        assertThat(objects.get(incomplete.originalKey())).isEqualTo(original);
        return incomplete;
    }

    private static void assertPrivateObject(String key) throws IOException {
        var url = URI.create(System.getenv("PIM_DAM_S3_ENDPOINT") + "/" + System.getenv("PIM_DAM_S3_BUCKET") + "/" + key);
        var connection = (HttpURLConnection) url.toURL().openConnection();
        connection.setConnectTimeout(2_000);
        connection.setReadTimeout(2_000);
        try {
            assertThat(connection.getResponseCode()).isEqualTo(403);
        } finally {
            connection.disconnect();
        }
    }

    private static CampaignBinaryLab lab(ApplicationContext app, CampaignAssetsLab campaign, Clock clock,
                                         PrivatePngObjects objects) {
        return new CampaignBinaryLab(ReviewedLocalizationLabIT.IDENTITY, AUTHOR, CONSUMER,
                Set.of(HERO, SHORT_TERM, HARBOR, UNVERIFIED, WITHDRAWN), store(app), objects,
                app.getBean(PlatformTransactionManager.class), clock, campaign);
    }

    private static CampaignBinaryStore store(ApplicationContext app) {
        return new CampaignBinaryStore(app.getBean(JdbcTemplate.class));
    }

    private static PrivatePngObjects objects(String endpoint) {
        return new LoopbackS3PngObjects(URI.create(endpoint), System.getenv("PIM_DAM_S3_BUCKET"),
                System.getenv("PIM_DAM_S3_ACCESS"), System.getenv("PIM_DAM_S3_SECRET"));
    }

    private static Identity revision(int index) {
        return new Identity(ASSETS.get(index).id(), 1);
    }

    private static byte[] fixture(int index) throws IOException {
        try (var stream = CampaignBinaryLabIT.class.getResourceAsStream("/dam-campaign/" + FIXTURES.get(index) + ".png")) {
            return stream.readAllBytes();
        }
    }

    private static byte[] original(int index) throws IOException {
        byte[] png = fixture(index);
        // Pad with an ignorable private PNG chunk to exercise the exact accepted upload ceiling.
        int length = CampaignPng.MAX_BYTES - png.length - 12;
        var padded = ByteBuffer.allocate(CampaignPng.MAX_BYTES);
        int end = png.length - 12;
        padded.put(png, 0, end).putInt(length).putInt(0x6e704144);
        padded.position(padded.position() + length);
        padded.putInt(crc(padded.array(), end + 4, length + 4));
        padded.put(png, end, 12);
        return padded.array();
    }

    private static int crc(byte[] bytes, int offset, int length) {
        var crc = new CRC32();
        crc.update(bytes, offset, length);
        return (int) crc.getValue();
    }
}
