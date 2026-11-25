package co.ehealth.platform.pharmacy.demander;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ClinicAccountSettingRepository extends JpaRepository<ClinicAccountSetting, UUID> {
}
