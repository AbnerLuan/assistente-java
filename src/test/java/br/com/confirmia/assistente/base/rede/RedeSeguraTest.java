package br.com.confirmia.assistente.base.rede;

import static br.com.confirmia.assistente.base.teste.FaixasInternas.MSG_INTERNO;
import static br.com.confirmia.assistente.base.teste.FaixasInternas.MSG_NAO_RESOLVE;
import static br.com.confirmia.assistente.base.teste.FaixasInternas.MSG_URL;
import static br.com.confirmia.assistente.base.teste.ResolvedorPorTabela.PUBLICO;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.rede.RedeSegura.Motivo;
import br.com.confirmia.assistente.base.teste.FaixasInternas;
import br.com.confirmia.assistente.base.teste.ResolvedorPorTabela;

/**
 * CA05.11 / D7 da spec 05: a guarda de rede interna (rede_segura.py), unitária. O DNS é sempre por tabela
 * ({@link ResolvedorPorTabela}); nenhum teste resolve nome pela rede. Portado de test_spec41_rede_segura.py (CA41.5 a
 * CA41.7, a parte que não depende de HTTP).
 *
 * <p>
 * Interface de produção esperada: {@code nucleo.ResolvedorDeNomes} (interface: {@code List<String> resolver(String host,
 * int porta) throws Exception}), {@code nucleo.RedeSegura(ResolvedorDeNomes)} com
 * {@code Optional<RedeSegura.Motivo> conferirUrl(String url, boolean permiteInterno)} (vazio = pode chamar),
 * {@code RedeSegura.Motivo} com {@code mensagem()} e {@code RedeSegura.TIMEOUT_DNS} (5 s), e
 * {@code nucleo.ResolvedorDoSistema} (o resolvedor de verdade, que resolve literal de IP sem consultar DNS).
 */
class RedeSeguraTest {

	private final ResolvedorPorTabela dns = new ResolvedorPorTabela();
	private final RedeSegura rede = new RedeSegura(dns);

	private Optional<Motivo> conferir(String url) {
		return rede.conferirUrl(url, false);
	}

	static Stream<String> internas() {
		return FaixasInternas.URLS.stream();
	}

	static Stream<String> publicos() {
		return FaixasInternas.PUBLICOS.stream();
	}

	// --- as faixas internas ---

	@ParameterizedTest
	@MethodSource("internas")
	void ca05_11_cada_faixa_interna_e_recusada_com_a_mensagem_exata(String url) {
		var motivo = conferir(url);
		assertThat(motivo).as(url).contains(Motivo.REDE_INTERNA);
		assertThat(motivo.get().mensagem()).isEqualTo(MSG_INTERNO);
	}

	@Test
	void ca05_11_as_tres_mensagens_de_recusa_sao_exatas() {
		assertThat(Motivo.REDE_INTERNA.mensagem()).isEqualTo(MSG_INTERNO);
		assertThat(Motivo.HOST_NAO_RESOLVE.mensagem()).isEqualTo(MSG_NAO_RESOLVE);
		assertThat(Motivo.URL_INVALIDA.mensagem()).isEqualTo(MSG_URL);
		assertThat(Motivo.values()).hasSize(3);
	}

	@ParameterizedTest
	@MethodSource("internas")
	void ca05_11_com_permite_rede_interna_a_url_e_aceita_mas_o_host_ainda_e_resolvido(String url) {
		assertThat(rede.conferirUrl(url, true)).as(url).isEmpty();
		assertThat(dns.chamadas()).as("o host é resolvido mesmo com a liberação").hasSize(1);
	}

	@Test
	void ca05_11_nome_que_resolve_para_interno_e_recusado() {
		FaixasInternas.NOMES_INTERNOS.forEach((nome, ips) -> dns.mapear(nome, ips.toArray(String[]::new)));
		for (String nome : FaixasInternas.NOMES_INTERNOS.keySet()) {
			assertThat(conferir("http://" + nome + "/hook")).as(nome).contains(Motivo.REDE_INTERNA);
		}
	}

	@Test
	void ca05_11_o_host_chega_ao_resolvedor_em_minusculas_como_o_hostname_do_python() {
		dns.mapear("localhost", "127.0.0.1");
		assertThat(conferir("http://LOCALHOST/hook")).contains(Motivo.REDE_INTERNA);
		assertThat(dns.chamadas()).containsExactly(new ResolvedorPorTabela.Chamada("localhost", 80));
	}

	@ParameterizedTest
	@MethodSource("misturas")
	void ca05_11_nome_com_ip_publico_e_privado_e_recusado(List<String> ips) {
		dns.mapear("misto.exemplo.test", ips.toArray(String[]::new));
		assertThat(conferir("http://misto.exemplo.test/hook")).contains(Motivo.REDE_INTERNA);
	}

	static Stream<List<String>> misturas() {
		return Stream.of(List.of(PUBLICO, "10.0.0.5"), List.of("10.0.0.5", PUBLICO), List.of(PUBLICO, "8.8.8.8", "::1"),
				List.of(PUBLICO, "2606:4700::1111", "fe80::1"));
	}

	@ParameterizedTest
	@MethodSource("publicos")
	void ca05_11_ips_publicos_vizinhos_das_faixas_internas_passam(String ip) {
		dns.mapear("vizinho.exemplo.test", ip);
		assertThat(conferir("http://vizinho.exemplo.test/hook")).as(ip).isEmpty();
	}

	@Test
	void ca05_11_nome_publico_simulado_passa_e_o_resolvedor_recebe_host_e_porta_certos() {
		dns.mapear("ok.exemplo.test", PUBLICO);
		assertThat(conferir("http://ok.exemplo.test:8080/hook")).isEmpty();
		assertThat(conferir("https://ok.exemplo.test/hook")).isEmpty();
		assertThat(conferir("http://ok.exemplo.test/hook")).isEmpty();
		assertThat(conferir("http://ok.exemplo.test:0/hook")).as("porta 0 vale como a padrão (partes.port or ...)").isEmpty();
		assertThat(dns.chamadas()).containsExactly(new ResolvedorPorTabela.Chamada("ok.exemplo.test", 8080),
				new ResolvedorPorTabela.Chamada("ok.exemplo.test", 443), new ResolvedorPorTabela.Chamada("ok.exemplo.test", 80),
				new ResolvedorPorTabela.Chamada("ok.exemplo.test", 80));
	}

	@Test
	void ca05_11_resolvedor_recebe_o_host_sem_colchetes_e_sem_usuario_e_senha() {
		conferir("http://[2606:4700::1111]:9000/x");
		conferir("http://u:p" + "@" + "exemplo.exemplo.test/x");
		assertThat(dns.chamadas()).containsExactly(new ResolvedorPorTabela.Chamada("2606:4700::1111", 9000),
				new ResolvedorPorTabela.Chamada("exemplo.exemplo.test", 80));
	}

	@Test
	void ca05_11_ipv4_mapeado_para_publico_passa_e_para_privado_nao() {
		assertThat(conferir("http://[::ffff:8.8.8.8]/x")).isEmpty();
		assertThat(conferir("http://[::ffff:10.0.0.1]/x")).contains(Motivo.REDE_INTERNA);
		assertThat(conferir("http://[::ffff:0a00:0001]/x")).contains(Motivo.REDE_INTERNA);
	}

	// --- não resolve ---

	@ParameterizedTest
	@ValueSource(strings = {"gaierror", "vazio", "lixo", "timeout", "excecao_estranha"})
	void ca05_11_host_que_nao_resolve_da_a_mensagem_de_nao_encontrado(String como) {
		switch (como) {
			case "gaierror" -> dns.naoResolve("sumiu.exemplo.test");
			case "vazio" -> dns.mapear("sumiu.exemplo.test");
			case "lixo" -> dns.mapear("sumiu.exemplo.test", "nao-e-ip");
			case "timeout" -> dns.levanta("sumiu.exemplo.test", new TimeoutException("dns"));
			default -> dns.levanta("sumiu.exemplo.test", new IllegalStateException("boom"));
		}
		var motivo = conferir("http://sumiu.exemplo.test/hook");
		assertThat(motivo).contains(Motivo.HOST_NAO_RESOLVE);
		assertThat(motivo.get().mensagem()).isEqualTo(MSG_NAO_RESOLVE);
	}

	@ParameterizedTest
	@ValueSource(strings = {"gaierror", "vazio", "timeout"})
	void ca05_11_mesmo_com_a_liberacao_do_dono_host_que_nao_resolve_nao_passa(String como) {
		switch (como) {
			case "gaierror" -> dns.naoResolve("sumiu.exemplo.test");
			case "vazio" -> dns.mapear("sumiu.exemplo.test");
			default -> dns.levanta("sumiu.exemplo.test", new TimeoutException("dns"));
		}
		assertThat(rede.conferirUrl("http://sumiu.exemplo.test/hook", true)).contains(Motivo.HOST_NAO_RESOLVE);
	}

	@Test
	void ca05_11_o_timeout_de_dns_e_de_5_segundos_com_ou_sem_liberacao() {
		assertThat(RedeSegura.TIMEOUT_DNS).isEqualTo(Duration.ofSeconds(5));
		ResolvedorDeNomes travado = (host, porta) -> {
			Thread.sleep(30_000);
			return List.of(PUBLICO);
		};
		var devagar = new RedeSegura(travado);
		for (boolean libera : new boolean[]{false, true}) {
			long inicio = System.nanoTime();
			var motivo = devagar.conferirUrl("http://lento.exemplo.test/x", libera);
			long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
			assertThat(motivo).as("libera=" + libera).contains(Motivo.HOST_NAO_RESOLVE);
			assertThat(ms).as("estourou o prazo de 5 s, nem antes nem muito depois").isBetween(4_500L, 8_000L);
		}
	}

	// --- URL inválida ---

	@ParameterizedTest
	@ValueSource(strings = {"http://127.0.0.1:99999/x", "http://[::1/x", "http:///x", "http://:80/x"})
	void ca05_11_url_malformada_da_endereco_invalido_sem_chamar_o_resolvedor(String url) {
		var motivo = conferir(url);
		assertThat(motivo).as(url).contains(Motivo.URL_INVALIDA);
		assertThat(motivo.get().mensagem()).isEqualTo(MSG_URL);
		assertThat(dns.chamadas()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"http://[zzzz]/x", "http://exemplo.exemplo.test:abc/x", "http://exemplo.exemplo.test:-1/x"})
	void ca05_11_outras_urls_malformadas_nunca_passam_e_nunca_derrubam(String url) {
		assertThat(conferir(url)).as(url).isPresent();
	}

	// --- reavaliação e falha do resolvedor ---

	@Test
	void ca05_11_rebinding_o_validador_roda_a_cada_chamada_sem_cache() {
		dns.mapear("muda.exemplo.test", PUBLICO);
		assertThat(conferir("http://muda.exemplo.test/hook")).isEmpty();
		dns.mapear("muda.exemplo.test", "10.0.0.9");
		assertThat(conferir("http://muda.exemplo.test/hook")).contains(Motivo.REDE_INTERNA);
		assertThat(dns.chamadas()).hasSize(2);
	}

	@Test
	void ca05_11_resolvedor_que_levanta_excecao_estranha_nao_derruba() {
		dns.levanta("x.exemplo.test", new RuntimeException("boom"));
		assertThat(conferir("http://x.exemplo.test/hook")).contains(Motivo.HOST_NAO_RESOLVE);
	}

	// --- o resolvedor de verdade, só com literais (nenhum DNS) ---

	@ParameterizedTest
	@ValueSource(strings = {"http://127.0.0.1/x", "http://[::1]/x", "http://10.0.0.5/x", "http://169.254.169.254/x",
			"http://[fe80::1]/x"})
	void ca05_11_o_resolvedor_do_sistema_recusa_literal_interno_sem_consultar_dns(String url) {
		var real = new RedeSegura(new ResolvedorDoSistema());
		assertThat(real.conferirUrl(url, false)).as(url).contains(Motivo.REDE_INTERNA);
		assertThat(real.conferirUrl(url, true)).as(url + " liberado").isEmpty();
	}

	@Test
	void ca05_11_o_resolvedor_do_sistema_aceita_literal_publico() {
		var real = new RedeSegura(new ResolvedorDoSistema());
		assertThat(real.conferirUrl("http://8.8.8.8/x", false)).isEmpty();
		assertThat(real.conferirUrl("http://[2606:4700:4700::1111]/x", false)).isEmpty();
	}
}
