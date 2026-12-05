package uk.gov.business.fundingdata;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import uk.gov.business.fundingdata.config.DatabaseUrl;

@SpringBootApplication
@ConfigurationPropertiesScan
public class FundingDataApi {

    public static void main(String[] args) {
        // Heroku gives the database as one address, DATABASE_URL. Spring needs its parts. An empty
        // DATABASE_URL is treated as not set, so the separate settings are used.
        String databaseUrl = System.getenv("DATABASE_URL");
        if (databaseUrl != null && !databaseUrl.isBlank()) {
            DatabaseUrl.settings(databaseUrl).forEach(System::setProperty);
        }

        SpringApplication.run(FundingDataApi.class, args);
    }
}
