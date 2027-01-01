package com.example.hebekery.config;

import com.example.hebekery.security.CustomAccessDeniedHandler;
import com.example.hebekery.security.JwtAuthenticationEntryPoint;
import com.example.hebekery.security.JwtAuthenticationFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final JwtAuthenticationEntryPoint unauthorizedHandler;
    private final CustomAccessDeniedHandler accessDeniedHandler;

    @Value("${cors.allowed-origins:http://localhost:3000,http://localhost:5173,http://localhost}")
    private String allowedOrigins;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter,
                          JwtAuthenticationEntryPoint unauthorizedHandler,
                          CustomAccessDeniedHandler accessDeniedHandler) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.unauthorizedHandler = unauthorizedHandler;
        this.accessDeniedHandler = accessDeniedHandler;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authConfig) throws Exception {
        return authConfig.getAuthenticationManager();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        List<String> origins = Arrays.stream((allowedOrigins == null ? "" : allowedOrigins).split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        configuration.setAllowedOrigins(origins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "X-Requested-With", "Origin"));
        configuration.setExposedHeaders(List.of("Authorization", "Content-Disposition"));
        configuration.setAllowCredentials(false);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(unauthorizedHandler)
                        .accessDeniedHandler(accessDeniedHandler)
                )
                .authorizeHttpRequests(auth -> auth
                        // OpenAPI / Swagger docs
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        // Health check probe
                        .requestMatchers("/api/health", "/api/health/**").permitAll()
                        // Public Assets & Static files
                        .requestMatchers("/", "/index.html", "/favicon.ico", "/css/**", "/js/**", "/images/**", "/uploads/**").permitAll()
                        // Public APIs
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers("/api/categories/admin/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/products/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/categories/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/contact/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/orders/track").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/payment/sepay/webhook").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/payment/sepay/orders/*/status").permitAll()
                        .requestMatchers("/api/vouchers/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/batches/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/loyalty/tiers").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/blogs/**").permitAll()
                        // Staff & Warehouse APIs
                        .requestMatchers("/api/warehouse/**", "/api/warehouse").hasAnyRole("ADMIN", "STAFF_WAREHOUSE")
                        .requestMatchers("/api/admin/inventory/**", "/api/admin/inventory").hasAnyRole("ADMIN", "STAFF_WAREHOUSE")
                        .requestMatchers("/api/upload/**").hasAnyRole("ADMIN", "STAFF_WAREHOUSE")
                        .requestMatchers("/api/admin/products/**", "/api/admin/products").hasAnyRole("ADMIN", "STAFF_WAREHOUSE")
                        // Staff & Sales APIs
                        .requestMatchers("/api/sales/**", "/api/sales").hasAnyRole("ADMIN", "STAFF_SALES")
                        .requestMatchers("/api/admin/orders/**", "/api/admin/orders").hasAnyRole("ADMIN", "STAFF_SALES")
                        .requestMatchers("/api/admin/contacts/**", "/api/admin/contacts").hasAnyRole("ADMIN", "STAFF_SALES")
                        .requestMatchers("/api/admin/reviews/**", "/api/admin/reviews").hasAnyRole("ADMIN", "STAFF_SALES")
                        // General Admin APIs
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        // Customer / Authenticated APIs
                        .requestMatchers(
                                "/api/user", "/api/user/**",
                                "/api/cart", "/api/cart/**",
                                "/api/checkout", "/api/checkout/**",
                                "/api/orders", "/api/orders/**",
                                "/api/reviews", "/api/reviews/**",
                                "/api/addresses", "/api/addresses/**"
                        ).authenticated()
                        .requestMatchers("/api/**").authenticated()
                        // Any remaining requests (e.g. legacy Thymeleaf views during transition)
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}
