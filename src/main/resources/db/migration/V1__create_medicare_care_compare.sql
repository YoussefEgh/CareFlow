-- Keep the source column order and names so COPY can validate the CSV header.
CREATE TABLE medicare_care_compare (
    "NPI" text NOT NULL CHECK ("NPI" ~ '^[0-9]{10}$'),
    "Ind_PAC_ID" text, "Ind_enrl_ID" text, "Provider Last Name" text,
    "Provider First Name" text, "Provider Middle Name" text, "suff" text,
    "gndr" text, "Cred" text, "Med_sch" text, "Grd_yr" text,
    "pri_spec" text, "sec_spec_1" text, "sec_spec_2" text, "sec_spec_3" text,
    "sec_spec_4" text, "sec_spec_all" text, "Telehlth" text,
    "Facility Name" text, "org_pac_id" text, "num_org_mem" text,
    "adr_ln_1" text, "adr_ln_2" text, "ln_2_sprs" text, "City/Town" text,
    "State" text, "ZIP Code" text, "Telephone Number" text,
    "ind_assgn" text, "grp_assgn" text, "adrs_id" text
);

-- A non-unique index retains every enrollment, affiliation and location for an NPI.
CREATE INDEX medicare_care_compare_npi_idx ON medicare_care_compare ("NPI");

-- Imports validate against the same columns and constraints before replacing live rows.
CREATE TABLE medicare_care_compare_staging (LIKE medicare_care_compare INCLUDING CONSTRAINTS);

-- Tag each upload so interrupted or concurrent imports cannot promote each other's rows.
ALTER TABLE medicare_care_compare_staging ADD COLUMN import_id uuid NOT NULL
    DEFAULT current_setting('careflow.import_id', true)::uuid;
CREATE INDEX medicare_care_compare_staging_import_idx ON medicare_care_compare_staging (import_id);
