package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA04.4: bloqueio de força bruta em memória (5 por IP ou por login em 60 s, 20 no total dos IPs). O tempo vem do
 * {@code RelogioDeTeste} (D5: a produção precisa ler o tempo do bloqueio de um relógio que o teste controla; sugestão:
 * um bean {@code Clock relogioMonotonico} ou o próprio {@code Clock} injetado). Portado de test_painel_api.py e
 * test_spec13_usuarios.py.
 */
class BloqueioDeLoginTest extends BaseDeSessao {

	private void falharDono(int n, String ip) {
		for (int i = 0; i < n; i++) {
			assertThat(status(entrarSemUsuario("errada", ip))).isEqualTo(401);
		}
	}

	@Test
	void ca04_4_bloqueia_na_sexta_tentativa_com_retry_after_e_nem_a_certa_entra() {
		// port: test_forca_bruta_bloqueia_na_sexta_tentativa
		falharDono(LIMITE, null);
		var r = entrarComoDono("errada");
		assertThat(status(r)).isEqualTo(429);
		assertThat(detalhe(r)).isEqualTo(MSG_BLOQUEIO);
		int espera = Integer.parseInt(cabecalho(r, "Retry-After"));
		assertThat(espera).isBetween(1, 61);
		var certa = entrarComoDono(adminPassword);
		assertThat(status(certa)).isEqualTo(429);
		assertThat(texto(certa)).doesNotContain("token");
	}

	@Test
	void ca04_4_retry_after_e_o_que_falta_da_janela() {
		falharDono(LIMITE, null);
		assertThat(cabecalho(entrarComoDono("x"), "Retry-After")).isEqualTo("61");
		relogio.avancar(Duration.ofSeconds(10));
		assertThat(cabecalho(entrarComoDono("x"), "Retry-After")).isEqualTo("51");
	}

	@Test
	void ca04_4_quatro_falhas_ainda_deixam_entrar() {
		// port: test_quatro_falhas_ainda_deixam_entrar
		falharDono(LIMITE - 1, null);
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(200);
	}

	@Test
	void ca04_4_429_nao_conta_como_nova_falha() {
		// port: test_429_nao_conta_como_nova_falha: se contasse, a janela seria renovada a cada tentativa
		falharDono(LIMITE, null);
		relogio.avancar(Duration.ofSeconds(30));
		for (int i = 0; i < 20; i++) {
			assertThat(status(entrarComoDono("x"))).isEqualTo(429);
		}
		relogio.avancar(Duration.ofSeconds(31));
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(200);
	}

	@Test
	void ca04_4_libera_depois_da_janela_e_nao_antes() {
		// port: test_bloqueio_vale_a_janela_inteira_e_libera_pelo_relogio; test_bloqueio_libera_depois_da_janela
		falharDono(LIMITE, null);
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(429);
		relogio.avancar(Duration.ofSeconds(59));
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(429);
		relogio.avancar(Duration.ofSeconds(2));
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(200);
	}

	@Test
	void ca04_4_falhas_parcialmente_antigas_nao_bloqueiam() {
		// port: test_falhas_parcialmente_antigas_nao_bloqueiam
		falharDono(LIMITE - 1, null);
		relogio.avancar(Duration.ofSeconds(3600));
		falharDono(LIMITE - 1, null);
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(200);
	}

	@Test
	void ca04_4_bloqueio_e_por_ip() {
		// port: test_bloqueio_e_por_ip
		falharDono(LIMITE, null);
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(429);
		assertThat(status(entrarComoDono(adminPassword, "203.0.113.9"))).isEqualTo(200);
	}

	@Test
	void ca04_4_x_forwarded_for_nao_contorna_o_bloqueio() {
		// port: test_x_forwarded_for_nao_contorna_o_bloqueio
		falharDono(LIMITE, null);
		for (int i = 0; i < 10; i++) {
			var b = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login")
					.contentType("application/json")
					.header("X-Forwarded-For", "198.51.100." + i)
					.header("X-Real-IP", "198.51.100." + i)
					.content(("{\"usuario\": \"dono\", \"senha\": \"" + adminPassword + "\"}").getBytes());
			assertThat(status(chamar(b))).isEqualTo(429);
		}
	}

	@Test
	void ca04_4_limite_global_de_20_somando_os_ips() {
		// port: test_forca_bruta_distribuida_bloqueia_no_limite_global
		int feitas = 0;
		for (int ip = 1; ip <= 29 && feitas < LIMITE_GLOBAL; ip++) {
			for (int i = 0; i < LIMITE - 1 && feitas < LIMITE_GLOBAL; i++) {
				assertThat(status(entrarSemUsuario("errada", ip(ip)))).isEqualTo(401);
				feitas++;
			}
		}
		assertThat(feitas).isEqualTo(LIMITE_GLOBAL);
		assertThat(status(entrarComoDono(adminPassword, "192.0.2.200"))).isEqualTo(429);
	}

	@Test
	void ca04_4_19_falhas_no_total_ainda_deixam_um_ip_novo_entrar() {
		int feitas = 0;
		for (int ip = 1; feitas < LIMITE_GLOBAL - 1; ip++) {
			for (int i = 0; i < LIMITE - 1 && feitas < LIMITE_GLOBAL - 1; i++) {
				entrarSemUsuario("errada", ip(ip));
				feitas++;
			}
		}
		assertThat(status(entrarComoDono(adminPassword, "192.0.2.200"))).isEqualTo(200);
	}

	@Test
	void ca04_4_login_certo_nao_zera_o_contador() {
		// port: test_login_certo_nao_zera_nem_quebra_contador
		falharDono(2, null);
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(200);
		falharDono(LIMITE - 2, null);
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(429);
	}

	@Test
	void ca04_4_cinco_falhas_mistas_bloqueiam_o_ip() {
		// port: test_ca13_7_cinco_falhas_mistas_bloqueiam_o_ip
		usuarioDoPython("ativo");
		for (String usuario : new String[]{"naoexiste", "ativo", "naoexiste2", "ativo", "x".repeat(61)}) {
			assertThat(status(entrar(usuario, "senha-errada-xx"))).isEqualTo(401);
		}
		var r = entrar("ativo", SENHA);
		assertThat(status(r)).isEqualTo(429);
		assertThat(cabecalho(r, "Retry-After")).isNotNull();
	}

	@Test
	void ca04_4_errar_a_senha_de_um_usuario_de_cinco_ips_bloqueia_so_o_login() {
		// port: test_ca13_7_errar_a_senha_de_um_usuario_nao_bloqueia_o_master_por_outro_ip; _bloqueio_por_login_vale...
		usuarioDoPython("alvo");
		for (int i = 1; i <= LIMITE; i++) {
			assertThat(status(entrar("alvo", "senha-errada-xx", "198.51.100." + i))).isEqualTo(401);
		}
		assertThat(status(entrar("alvo", SENHA, "198.51.100.99"))).isEqualTo(429);
		assertThat(status(entrarComoDono(adminPassword, "198.51.100.99"))).isEqualTo(200);
		// o IP .1 tem 1 falha só, o dono não tem chave de login e a soma global é 5 (< 20): o Python deixa entrar
		// (rotas.py:241-256); o 429 aqui não existia no teste do Python
		assertThat(status(entrarComoDono(adminPassword, "198.51.100.1"))).isEqualTo(200);
	}

	@Test
	void ca04_4_bloqueio_por_login_ignora_caixa_e_espacos() {
		// port: test_ca13_7_bloqueio_por_login_ignora_caixa_e_espacos
		usuarioDoPython("alvo");
		String[] variantes = {"alvo", "ALVO", " Alvo ", "aLvO", "alvo  "};
		for (int i = 0; i < variantes.length; i++) {
			assertThat(status(entrar(variantes[i], "senha-errada-xx", ip(i + 1)))).isEqualTo(401);
		}
		assertThat(status(entrar("alvo", SENHA, ip(99)))).isEqualTo(429);
	}

	@Test
	void ca04_4_login_invalido_conta_so_no_ip_e_as_falhas_por_login_ficam_fora_da_soma_global() {
		// login fora do formato não tem chave de login; e 5 falhas de UM login em 5 IPs somam 5 (não 10) no global
		for (int i = 1; i <= LIMITE; i++) {
			assertThat(status(entrar("a".repeat(61), "x", ip(i)))).isEqualTo(401);
		}
		assertThat(status(entrar("a".repeat(61), "x", ip(99)))).isEqualTo(401);
		usuarioDoPython("alvo");
		assertThat(status(entrar("alvo", SENHA, ip(98)))).isEqualTo(200);
	}

	@Test
	void ca04_4_a_troca_de_senha_com_atual_errada_conta_e_bloqueia() {
		// port: test_senha_atual_errada_da_422_conta_no_bloqueio_e_nao_derruba
		var pronto = prontoPelaApi("trocador", Map_.vazio());
		for (int i = 0; i < LIMITE; i++) {
			var r = json("POST", "/api/auth/senha", pronto.token(),
					mapa("senha_atual", "errada-errada", "senha_nova", SENHA_OUTRA));
			assertThat(status(r)).isEqualTo(422);
		}
		var r = json("POST", "/api/auth/senha", pronto.token(), mapa("senha_atual", pronto.senha(), "senha_nova",
				SENHA_OUTRA));
		assertThat(status(r)).isEqualTo(429);
		assertThat(cabecalho(r, "Retry-After")).isNotNull();
		assertThat(status(obter("/api/eu", pronto.token()))).isEqualTo(200);
	}

	/** 30 tentativas simultâneas do dono: só 5 chegam a 401, as outras 25 dão 429 (check e contagem atômicos). */
	@RepeatedTest(3)
	void ca04_4_30_tentativas_simultaneas_do_dono_nao_passam_do_limite() throws Exception {
		// port: test_forca_bruta_simultanea_nao_passa_do_limite
		var codigos = simultaneas(30, i -> entrarComoDono("errada-" + i, "192.0.2.50"));
		assertThat(codigos.stream().filter(c -> c == 401).count()).isEqualTo(LIMITE);
		assertThat(codigos.stream().filter(c -> c == 429).count()).isEqualTo(30 - LIMITE);
	}

	/** 30 simultâneas no mesmo usuário (com scrypt no meio): a rechecagem depois do scrypt segura o limite. */
	@RepeatedTest(3)
	void ca04_4_30_tentativas_simultaneas_de_usuario_nao_passam_do_limite() throws Exception {
		// port: test_forca_bruta_em_paralelo_nao_passa_do_limite (10 -> 30)
		usuarioDoPython("alvo");
		var codigos = simultaneas(30, i -> entrar("alvo", "errada-" + String.format("%04d", i), "192.0.2.51"));
		assertThat(codigos.stream().filter(c -> c == 401).count()).isLessThanOrEqualTo(LIMITE);
		assertThat(codigos).allMatch(c -> c == 401 || c == 429);
		assertThat(codigos.stream().filter(c -> c == 429).count()).isGreaterThanOrEqualTo(30 - LIMITE);
	}

	/** O mesmo login de 30 IPs diferentes ao mesmo tempo: o limite por login também vale na concorrência. */
	@RepeatedTest(3)
	void ca04_4_30_tentativas_simultaneas_do_mesmo_login_de_ips_diferentes() throws Exception {
		usuarioDoPython("alvo");
		var codigos = simultaneas(30, i -> entrar("alvo", "errada-" + String.format("%04d", i), "198.51.100." + (i + 1)));
		assertThat(codigos.stream().filter(c -> c == 401).count()).isLessThanOrEqualTo(LIMITE);
		assertThat(codigos).allMatch(c -> c == 401 || c == 429);
	}

	/** 30 IPs diferentes, 1 falha cada, dono: não passa de 20 no total. */
	@RepeatedTest(3)
	void ca04_4_simultaneas_de_30_ips_nao_passam_do_limite_global() throws Exception {
		var codigos = simultaneas(40, i -> entrarComoDono("errada-" + i, "198.51.100." + (i + 1)));
		assertThat(codigos.stream().filter(c -> c == 401).count()).isLessThanOrEqualTo(LIMITE_GLOBAL);
		assertThat(codigos).allMatch(c -> c == 401 || c == 429);
	}

	private List<Integer> simultaneas(int n, java.util.function.IntFunction<MvcResult> tentativa) throws Exception {
		var pool = Executors.newFixedThreadPool(n);
		var largada = new CountDownLatch(1);
		var futuros = new ArrayList<Future<Integer>>();
		try {
			for (int i = 0; i < n; i++) {
				int k = i;
				futuros.add(pool.submit(Propaga.call(() -> {
					largada.await();
					return status(tentativa.apply(k));
				})));
			}
			largada.countDown();
			var saida = new ArrayList<Integer>();
			for (var f : futuros) {
				saida.add(f.get());
			}
			return saida;
		}
		finally {
			pool.shutdownNow();
		}
	}

	/** Mapa vazio sem importar java.util.Map duas vezes. */
	private static final class Map_ {
		static java.util.Map<String, String> vazio() {
			return java.util.Map.of();
		}
	}
}
