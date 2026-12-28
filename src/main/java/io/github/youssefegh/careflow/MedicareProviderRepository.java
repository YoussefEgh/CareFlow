package io.github.youssefegh.careflow;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MedicareProviderRepository {

    private final JdbcTemplate jdbc;

    public MedicareProviderRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // Return all source rows for an NPI so separate affiliations and locations survive.
    public List<MedicareProviderRow> findByNpi(String npi) {
        return jdbc.query("SELECT * FROM medicare_care_compare WHERE \"NPI\" = ?", (rs, row) ->
                new MedicareProviderRow(rs.getString("NPI"), rs.getString("Ind_PAC_ID"), rs.getString("Ind_enrl_ID"),
                        rs.getString("Provider First Name"), rs.getString("Provider Last Name"),
                        rs.getString("Provider Middle Name"), rs.getString("suff"), rs.getString("Cred"),
                        rs.getString("pri_spec"), rs.getString("sec_spec_1"), rs.getString("sec_spec_2"),
                        rs.getString("sec_spec_3"), rs.getString("sec_spec_4"), rs.getString("sec_spec_all"),
                        rs.getString("Facility Name"), rs.getString("org_pac_id"), rs.getString("num_org_mem"),
                        rs.getString("adr_ln_1"), rs.getString("adr_ln_2"), rs.getString("ln_2_sprs"),
                        rs.getString("City/Town"), rs.getString("State"), rs.getString("ZIP Code"),
                        rs.getString("Telephone Number"), rs.getString("adrs_id")), npi);
    }
}
