package br.com.confirmia.assistente.servicos;

import static br.com.confirmia.assistente.base.teste.FaixasInternas.MSG_INTERNO;
import static br.com.confirmia.assistente.base.teste.FaixasInternas.MSG_NAO_RESOLVE;
import static br.com.confirmia.assistente.base.teste.FaixasInternas.MSG_URL;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.ConfigDoResolvedor;
import br.com.confirmia.assistente.base.teste.FaixasInternas;
import br.com.confirmia.assistente.base.teste.ResolvedorPorTabela;
import br.com.confirmia.assistente.painel.BaseDePainel;
import tools.jackson.databind.JsonNode;

/**
 * CA05.11 de ponta a ponta (D7), pelos dois testes de serviço, com o DNS simulado por tabela
 * ({@link ConfigDoResolvedor} troca o {@code ResolvedorDeNomes} da aplicação): cada faixa interna é recusada com a
 * mensagem exata, nome não resolvido e URL inválida têm as suas, e em nenhum caso um pedido sai (o {@link ServicoFalso}
 * não recebe nada). Portado de test_spec41_rede_segura.py (CA41.5, CA41.6 e CA41.14, a parte HTTP).
 *
 * <p>
 * Nada aqui conecta a um nome: só IP literal e nome recusado antes de qualquer conexão (nenhum DNS real).
 */
@ExtendWith(OutputCaptureExtension.class)
@Import(ConfigDoResolvedor.class)
class RedeSeguraNoTestarTest extends BaseDePainel {

	private static final ServicoFalso falso = ServicoFalso.compartilhado();

	@Autowired
	private ResolvedorPorTabela dns;

	@BeforeEach
	void zerar() {
		dns.zerar();
		falso.zerar();
	}

	static Stream<String> internas() {
		return FaixasInternas.URLS.stream();
	}

	private MvcResult semId(String url, String token, Object... extra) {
		var corpo = mapa("nome", "T", "webhook_url", url);
		for (int i = 0; i < extra.length; i += 2) {
			corpo.put((String) extra[i], extra[i + 1]);
		}
		return json("POST", "/api/servicos/testar", token, corpo);
	}

	private MvcResult comId(String url, String token) {
		long id = servico("S-" + System.nanoTime(), url, "{}", 1, 0);
		return semCorpo("POST", "/api/servicos/" + id + "/testar", token);
	}

	private void recusado(MvcResult r, String mensagem) {
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		JsonNode c = corpo(r);
		assertThat(chaves(c)).containsExactlyInAnyOrder("ok", "status", "tempo_ms", "corpo", "erro");
		assertThat(c.get("ok").asBoolean()).isFalse();
		assertThat(c.get("status").isNull()).isTrue();
		assertThat(c.get("corpo").isNull()).isTrue();
		assertThat(c.get("erro").asString()).isEqualTo(mensagem);
		assertThat(c.get("tempo_ms").isIntegralNumber()).isTrue();
		assertThat(falso.pedidos()).as("nenhum pedido sai").isEmpty();
	}

	@ParameterizedTest
	@MethodSource("internas")
	void ca05_11_cada_faixa_interna_e_recusada_sem_pedido_nos_dois_testes(String url) {
		recusado(semId(url, tokenDoDono()), MSG_INTERNO);
		recusado(comId(url, tokenDoDono()), MSG_INTERNO);
		// port: test_ca41_5_sem_id_recusa_endereco_interno, test_ca41_5_com_id_recusa_endereco_interno
	}

	@Test
	void ca05_11_nome_que_resolve_para_interno_e_recusado_nos_dois_testes() {
		FaixasInternas.NOMES_INTERNOS.forEach((nome, ips) -> dns.mapear(nome, ips.toArray(String[]::new)));
		for (String nome : FaixasInternas.NOMES_INTERNOS.keySet()) {
			recusado(semId("http://" + nome + "/hook", tokenDoDono()), MSG_INTERNO);
			recusado(comId("http://" + nome + "/hook", tokenDoDono()), MSG_INTERNO);
		}
		// port: test_ca41_5_nome_que_resolve_para_interno_e_recusado_nos_dois_testes
	}

	@Test
	void ca05_11_nome_com_ip_publico_e_privado_e_recusado() {
		dns.mapear("misto.exemplo.test", ResolvedorPorTabela.PUBLICO, "10.0.0.5");
		dns.mapear("misto6.exemplo.test", ResolvedorPorTabela.PUBLICO, "2606:4700::1111", "fe80::1");
		for (String nome : List.of("misto.exemplo.test", "misto6.exemplo.test")) {
			recusado(semId("http://" + nome + "/hook", tokenDoDono()), MSG_INTERNO);
			recusado(comId("http://" + nome + "/hook", tokenDoDono()), MSG_INTERNO);
		}
		// port: test_ca41_5_dns_com_publico_e_privado_recusa
	}

	@ParameterizedTest
	@ValueSource(strings = {"gaierror", "vazio", "lixo", "timeout"})
	void ca05_11_nome_nao_resolvido_da_mensagem_de_nao_encontrado(String como) {
		switch (como) {
			case "gaierror" -> dns.naoResolve("sumiu.exemplo.test");
			case "vazio" -> dns.mapear("sumiu.exemplo.test");
			case "lixo" -> dns.mapear("sumiu.exemplo.test", "nao-e-ip");
			default -> dns.levanta("sumiu.exemplo.test", new TimeoutException("dns"));
		}
		recusado(semId("http://sumiu.exemplo.test/hook", tokenDoDono()), MSG_NAO_RESOLVE);
		recusado(comId("http://sumiu.exemplo.test/hook", tokenDoDono()), MSG_NAO_RESOLVE);
		// port: test_ca41_5_host_que_nao_resolve_e_recusado
	}

	@Test
	void ca05_11_nome_nao_resolvido_continua_recusado_mesmo_com_a_liberacao_do_dono() {
		dns.naoResolve("sumiu.exemplo.test");
		recusado(semId("http://sumiu.exemplo.test/hook", tokenDoDono(), "permite_rede_interna", true), MSG_NAO_RESOLVE);
		long id = servico("liberado", "http://sumiu.exemplo.test/hook", "{}", 1, 1);
		recusado(semCorpo("POST", "/api/servicos/" + id + "/testar", tokenDoDono()), MSG_NAO_RESOLVE);
		// port: test_ca41_7_liberado_ainda_recusa_host_que_nao_resolve
	}

	@ParameterizedTest
	@ValueSource(strings = {"http://127.0.0.1:99999/x", "http://[::1/x", "http:///x", "http://:80/x"})
	void ca05_11_url_invalida_da_endereco_do_servico_invalido_sem_resolver_nem_chamar(String url) {
		recusado(semId(url, tokenDoDono()), MSG_URL);
		recusado(comId(url, tokenDoDono()), MSG_URL);
		assertThat(dns.chamadas()).isEmpty();
		// port: test_ca41_5_url_malformada_nao_derruba_e_nao_chama
	}

	@Test
	void ca05_11_o_resolvedor_recebe_o_host_sem_colchetes_em_minusculas_e_a_porta() {
		dns.mapear("localhost", "127.0.0.1");
		recusado(semId("http://[::1]:9000/x", tokenDoDono()), MSG_INTERNO);
		recusado(semId("http://LOCALHOST:8123/x", tokenDoDono()), MSG_INTERNO);
		recusado(semId("https://[::1]/x", tokenDoDono()), MSG_INTERNO);
		assertThat(dns.chamadas()).containsExactly(new ResolvedorPorTabela.Chamada("::1", 9000),
				new ResolvedorPorTabela.Chamada("localhost", 8123), new ResolvedorPorTabela.Chamada("::1", 443));
	}

	@Test
	void ca05_11_rebinding_o_nome_e_reavaliado_a_cada_teste() {
		dns.mapear("muda.exemplo.test", "10.0.0.9");
		recusado(semId("http://muda.exemplo.test/hook", tokenDoDono()), MSG_INTERNO);
		dns.mapear("muda.exemplo.test", "192.168.0.9");
		recusado(semId("http://muda.exemplo.test/hook", tokenDoDono()), MSG_INTERNO);
		assertThat(dns.chamadas()).hasSize(2);
	}

	@Test
	void ca05_11_resolvedor_que_levanta_excecao_estranha_nao_da_500() {
		dns.levanta("x.exemplo.test", new IllegalStateException("boom"));
		recusado(semId("http://x.exemplo.test/hook", tokenDoDono()), MSG_NAO_RESOLVE);
	}

	// --- a recusa não vaza e não grava ---

	@Test
	void ca05_11_resposta_log_e_banco_da_recusa_nao_trazem_url_nem_headers(CapturedOutput saida) {
		String url = "http://10.9.8.7:8080/rota-secreta?token=tokenquery41";
		var headers = Map.of("Authorization", "Bearer segredo-41-xyz", "X-Chave", "chave-41");
		var r1 = json("POST", "/api/servicos/testar", tokenDoDono(),
				mapa("nome", "T", "webhook_url", url, "headers", headers));
		long id = servico("com-segredo", url, "{\"Authorization\": \"Bearer segredo-41-xyz\", \"X-Chave\": \"chave-41\"}", 1, 0);
		var r2 = semCorpo("POST", "/api/servicos/" + id + "/testar", tokenDoDono());
		for (MvcResult r : List.of(r1, r2)) {
			recusado(r, MSG_INTERNO);
			for (String proibido : List.of("tokenquery41", "rota-secreta", "10.9.8.7", "segredo-41-xyz", "chave-41")) {
				assertThat(texto(r)).doesNotContain(proibido);
			}
		}
		for (String proibido : List.of("tokenquery41", "rota-secreta", "10.9.8.7", "segredo-41-xyz", "chave-41", "Authorization")) {
			assertThat(saida.getAll()).as("log: " + proibido).doesNotContain(proibido);
		}
		assertThat(auditoriaTodas().toString()).doesNotContain("segredo-41-xyz").doesNotContain("tokenquery41");
		// port: test_ca41_14_resposta_e_log_do_teste_recusado_nao_trazem_segredos
	}

	@Test
	void ca05_11_a_recusa_nao_cria_servico() {
		long antes = contarServicos();
		recusado(semId("http://127.0.0.1/hook", tokenDoDono()), MSG_INTERNO);
		assertThat(contarServicos()).isEqualTo(antes);
		// port: test_ca41_5_recusa_nao_grava_nem_cria_servico
	}

	@Test
	void ca05_11_ao_salvar_nao_resolve_o_dns_um_servico_interno_pode_ser_cadastrado_e_editado() {
		var r = post("/api/servicos", tokenDoDono(), mapa("nome", "Interno", "webhook_url", "http://127.0.0.1/hook"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		long id = inteiro(r, "id");
		var e = put("/api/servicos/" + id, tokenDoDono(), mapa("nome", "Interno", "webhook_url", "http://10.0.0.1/hook"));
		assertThat(status(e)).isEqualTo(200);
		assertThat(dns.chamadas()).isEmpty();
		// port: test_ca41_5_ao_salvar_nao_resolve_o_dns
	}

	@Test
	void ca05_11_sem_token_nao_testa_nem_resolve() {
		espera(json("POST", "/api/servicos/testar", null, mapa("webhook_url", "http://127.0.0.1/")), 401, AUSENTE);
		assertThat(dns.chamadas()).isEmpty();
		assertThat(falso.pedidos()).isEmpty();
		// port: test_ca41_5_sem_token_nao_testa
	}

	@Test
	void ca05_11_o_usuario_so_ver_nao_testa_nem_resolve() {
		String ver = usuario("leitor", Map.of("servicos", "ver"));
		espera(semId("http://10.0.0.5/x", ver, "permite_rede_interna", true), 403, "servicos");
		assertThat(dns.chamadas()).isEmpty();
		assertThat(falso.pedidos()).isEmpty();
		// port: test_ca41_8_quem_so_ve_nao_cria_nem_testa
	}
}
