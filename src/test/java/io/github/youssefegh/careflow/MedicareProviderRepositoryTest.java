package io.github.youssefegh.careflow;

import java.io.StringReader;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Arrays;
import java.util.stream.Collectors;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.PGConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class MedicareProviderRepositoryTest {

    @Container
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:17"));
    private static DriverManagerDataSource dataSource;
    private static JdbcTemplate jdbc;
    private static MedicareProviderRepository repository;

    private static final String HEADER = "NPI,Ind_PAC_ID,Ind_enrl_ID,Provider Last Name,Provider First Name,"
            + "Provider Middle Name,suff,gndr,Cred,Med_sch,Grd_yr,pri_spec,sec_spec_1,sec_spec_2,sec_spec_3,"
            + "sec_spec_4,sec_spec_all,Telehlth,Facility Name,org_pac_id,num_org_mem,adr_ln_1,adr_ln_2,"
            + "ln_2_sprs,City/Town,State,ZIP Code,Telephone Number,ind_assgn,grp_assgn,adrs_id\n";
    private static final String COLUMNS = Arrays.stream(HEADER.trim().split(","))
            .map(column -> "\"" + column + "\"").collect(Collectors.joining(","));
    private static final String IMPORT_ID = "00000000-0000-0000-0000-000000000001";

    // Apply the real migration to an isolated PostgreSQL container.
    @BeforeAll
    static void setUp() {
        dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        repository = new MedicareProviderRepository(jdbc);
    }

    @BeforeEach
    void clearTables() {
        jdbc.execute("TRUNCATE medicare_care_compare, medicare_care_compare_staging");
    }

    // Multiple source rows retain separate affiliations, suites, specialties and blank phones.
    @Test
    void findsAllRowsByNpi() throws Exception {
        importFixture(HEADER + row("1952557316", "ENROLL1", "\"Clinic, LLC\"", "ORG1", "Suite 1", "", "Y")
                + row("1952557316", "ENROLL2", "Other Clinic", "ORG2", "Suite 2", "8475550100", "")
                + row("1111111111", "ENROLL3", "Other", "ORG3", "Suite 3", "8475550101", ""));
        var rows = repository.findByNpi("1952557316");
        assertEquals(2, rows.size());
        var first = rows.stream().filter(r -> "ENROLL1".equals(r.enrollmentId())).findFirst().orElseThrow();
        var second = rows.stream().filter(r -> "ENROLL2".equals(r.enrollmentId())).findFirst().orElseThrow();
        assertEquals("Clinic, LLC", first.facilityName());
        assertEquals("ORG1", first.organizationPacId());
        assertEquals("Suite 1", first.addressLine2());
        assertEquals("Y", first.addressLine2Suppressed());
        assertNull(first.phone());
        assertEquals("CARDIOLOGY", first.primarySpecialty());
        assertEquals("INTERNAL MEDICINE", first.secondarySpecialty1());
        assertEquals("Suite 2", second.addressLine2());
        assertEquals("8475550100", second.phone());
        assertTrue(repository.findByNpi("9999999999").isEmpty());
    }

    // Replacement is repeatable and a malformed refresh leaves the previous rows intact.
    @Test
    void replacementIsRepeatableAndRollsBackOnInvalidInput() throws Exception {
        String valid = HEADER + row("1952557316", "ENROLL1", "Clinic", "ORG1", "Suite 1", "", "")
                + row("1952557316", "ENROLL2", "Other", "ORG2", "Suite 2", "123", "");
        importFixture(valid);
        importFixture(valid);
        assertEquals(2, repository.findByNpi("1952557316").size());
        assertThrows(SQLException.class, () -> importFixture(HEADER + row("invalid", "E", "C", "O", "", "", "")));
        assertThrows(SQLException.class, () -> importFixture("wrong,header\n1,2\n"));
        assertThrows(SQLException.class, () -> importFixture(HEADER));
        assertEquals(2, repository.findByNpi("1952557316").size());
    }

    // Exercise PostgreSQL's COPY and transactional replacement with a small in-memory CSV.
    private static void importFixture(String csv) throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("SET careflow.import_id = '" + IMPORT_ID + "'");
                long count = connection.unwrap(PGConnection.class).getCopyAPI().copyIn(
                        "COPY medicare_care_compare_staging (" + COLUMNS + ") FROM STDIN WITH (FORMAT csv, HEADER MATCH)",
                        new StringReader(csv));
                if (count == 0) throw new SQLException("CSV contains no data rows");
                statement.execute("TRUNCATE medicare_care_compare");
                statement.execute("INSERT INTO medicare_care_compare SELECT " + COLUMNS
                        + " FROM medicare_care_compare_staging WHERE import_id = '" + IMPORT_ID + "'");
                statement.execute("DELETE FROM medicare_care_compare_staging WHERE import_id = '" + IMPORT_ID + "'");
                connection.commit();
            } catch (Exception ex) {
                connection.rollback();
                throw ex;
            }
        }
    }

    private static String row(String npi, String enrollment, String facility, String org, String suite,
            String phone, String suppressed) {
        return String.join(",", List.of(npi, "PAC", enrollment, "BALEK", "MARK", "", "", "M", "MD", "",
                "", "CARDIOLOGY", "INTERNAL MEDICINE", "", "", "", "INTERNAL MEDICINE", "", facility,
                org, "2", "804 WOODFIELD RD", suite, suppressed, "SCHAUMBURG", "IL", "601734776", phone,
                "Y", "Y", "ADDRESS")) + "\n";
    }
}
