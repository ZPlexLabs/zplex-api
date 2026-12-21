package zechs.zplex.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import zechs.zplex.auth.service.UserService;

@Component
public class UserSetup implements ApplicationRunner {

    private final UserService userService;
    private final String adminPassword;

    public UserSetup(UserService userService, @Value("${ADMIN_PASSWORD:}") String adminPassword) {
        this.userService = userService;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        userService.createAdminUser(adminPassword);
    }
}
