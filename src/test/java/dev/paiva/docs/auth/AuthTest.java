package dev.paiva.docs.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

import dev.paiva.docs.IntegrationTest;

class AuthTest extends IntegrationTest {

    static final String SENHA = "uma-senha-bem-longa-123";

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    StringRedisTemplate redis;

    @BeforeEach
    void limpaContadores() {
        redis.getConnectionFactory().getConnection().serverCommands().flushAll();
    }

    // ---------- cadastro ----------

    @Test
    void cadastraEGuardaSoOHashArgon2id() throws Exception {
        String email = novoEmail();
        register(email, SENHA).andExpect(status().isCreated()).andExpect(jsonPath("$.email").value(email));

        String hash = jdbc.queryForObject("select password_hash from users where email = ?", String.class, email);
        assertThat(hash).startsWith("$argon2id$").doesNotContain(SENHA);
    }

    @Test
    void emailDuplicadoMesmoComMaiusculas() throws Exception {
        String email = novoEmail();
        register(email, SENHA).andExpect(status().isCreated());
        register(email.toUpperCase(), SENHA).andExpect(status().isConflict());
    }

    @Test
    void rejeitaSenhaCurtaEEmailInvalido() throws Exception {
        register(novoEmail(), "curta").andExpect(status().isBadRequest());
        register("nao-e-email", SENHA).andExpect(status().isBadRequest());
    }

    // ---------- login ----------

    @Test
    void loginDevolveTokensEAcessaRotaProtegida() throws Exception {
        String email = novoEmail();
        register(email, SENHA);
        String body = login(email, SENHA).andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        String access = JsonPath.read(body, "$.accessToken");
        mvc.perform(get("/v1/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void senhaErradaEEmailInexistenteRespondemIgual() throws Exception {
        String email = novoEmail();
        register(email, SENHA);
        String senhaErrada = login(email, "senha-errada-qualquer").andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String semConta = login(novoEmail(), SENHA).andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        assertThat(senhaErrada).isEqualTo(semConta);
    }

    // ---------- token de acesso ----------

    @Test
    void rotaProtegidaSemTokenOuComTokenAdulterado() throws Exception {
        mvc.perform(get("/v1/me")).andExpect(status().isUnauthorized());

        String email = novoEmail();
        register(email, SENHA);
        String access = JsonPath.read(login(email, SENHA).andReturn().getResponse().getContentAsString(), "$.accessToken");
        // Troca um caractere da assinatura: o token deixa de valer.
        String adulterado = access.substring(0, access.length() - 2) + (access.endsWith("A") ? "BB" : "AA");
        mvc.perform(get("/v1/me").header("Authorization", "Bearer " + adulterado)).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenNaoLevaDadoPessoal() throws Exception {
        String email = novoEmail();
        register(email, SENHA);
        String access = JsonPath.read(login(email, SENHA).andReturn().getResponse().getContentAsString(), "$.accessToken");
        String payload = new String(java.util.Base64.getUrlDecoder().decode(access.split("\\.")[1]));
        assertThat(payload).doesNotContain(email);
    }

    // ---------- refresh token ----------

    @Test
    void refreshTokenVemEmCookieProtegido() throws Exception {
        String email = novoEmail();
        register(email, SENHA);
        String setCookie = login(email, SENHA).andReturn().getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/v1/auth");
    }

    @Test
    void refreshSemCookieEhRecusado() throws Exception {
        mvc.perform(post("/v1/auth/refresh")).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshRotacionaEReusoRevogaTodasAsSessoes() throws Exception {
        String email = novoEmail();
        register(email, SENHA);
        String r1 = refreshCookie(login(email, SENHA));

        String r2 = refreshCookie(refresh(r1).andExpect(status().isOk()));
        assertThat(r2).isNotEqualTo(r1);

        // Alguém reusa o token antigo (roubado): é recusado...
        refresh(r1).andExpect(status().isUnauthorized());
        // ...e o token novo, legítimo, também morre. O usuário precisa logar de novo.
        refresh(r2).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutInvalidaORefreshToken() throws Exception {
        String email = novoEmail();
        register(email, SENHA);
        String r1 = refreshCookie(login(email, SENHA));
        mvc.perform(post("/v1/auth/logout").cookie(new Cookie("refresh_token", r1)))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("Max-Age=0")));
        refresh(r1).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshTokenNoBancoEstaComHash() throws Exception {
        String email = novoEmail();
        register(email, SENHA);
        String r1 = refreshCookie(login(email, SENHA));
        Integer emClaro = jdbc.queryForObject("select count(*) from refresh_tokens where token_hash = ?", Integer.class, r1);
        assertThat(emClaro).isZero();
    }

    // ---------- força bruta ----------

    @Test
    void bloqueiaContaDepoisDeCincoFalhas() throws Exception {
        String email = novoEmail();
        register(email, SENHA);
        for (int i = 0; i < 5; i++) {
            login(email, "senha-errada-" + i).andExpect(status().isUnauthorized());
        }
        // Agora nem a senha certa entra, até a janela expirar.
        login(email, SENHA).andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
    }

    @Test
    void limitaTentativasPorIp() throws Exception {
        for (int i = 0; i < 20; i++) {
            login(novoEmail(), SENHA).andExpect(status().isUnauthorized());
        }
        login(novoEmail(), SENHA).andExpect(status().isTooManyRequests());
    }

    // ---------- helpers ----------

    static String novoEmail() {
        return "u-" + UUID.randomUUID() + "@exemplo.com";
    }

    ResultActions register(String email, String senha) throws Exception {
        return mvc.perform(post("/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + senha + "\"}"));
    }

    ResultActions login(String email, String senha) throws Exception {
        return mvc.perform(post("/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + senha + "\"}"));
    }

    ResultActions refresh(String token) throws Exception {
        return mvc.perform(post("/v1/auth/refresh").cookie(new Cookie("refresh_token", token)));
    }

    static String refreshCookie(ResultActions r) {
        return r.andReturn().getResponse().getCookie("refresh_token").getValue();
    }
}
