package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA13.10 e CA13.11: o login em {@code /auth} (um por vez, cache, renovação a 60 s do fim ou a 20% da validade, bloqueio de 10 s depois de
 * erro) e o envio ao {@code /integracao} com o Bearer (401 invalida e repete uma vez com o mesmo idPedido, ConnectError repete uma vez
 * depois de 5 s). O tempo do token é o Monotonico (o RelogioDeTeste avança os dois).
 */
@Timeout(180)
class GatewayTokenTest extends BaseDoGateway {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	private static final String BEARER = GatewayFalso.PREFIXO_BEARER;

	// port: test_spec28_gateway.py::test_ca28_6_um_login_para_50_pedidos_simultaneos
	@Test
	void ca13_10_50_pedidos_simultaneos_fazem_um_login_so() throws Exception {
		gwFalso.atrasoAuthMs = 50;
		var futuros = new ArrayList<CompletableFuture<String>>();
		for (int i = 0; i < 50; i++) {
			futuros.add(CompletableFuture.supplyAsync(Propaga.supply(() -> tokenDoGateway.obterToken()), c -> Thread.ofVirtual().start(Propaga.run(c))));
		}
		var tokens = new java.util.HashSet<String>();
		for (var f : futuros) {
			tokens.add(f.get(30, java.util.concurrent.TimeUnit.SECONDS));
		}
		assertThat(gwFalso.logins.get()).isEqualTo(1);
		assertThat(tokens).containsExactly(BEARER + "1");
		var login = gwFalso.requisicoes().getFirst();
		assertThat(login.metodo()).isEqualTo("POST");
		assertThat(login.caminho()).isEqualTo(GatewayFalso.BASE + "/auth");
		assertThat(login.header("x-client-id")).isEqualTo(GatewayFalso.CLIENT_ID);
		assertThat(login.header("x-client-secret")).isEqualTo(GatewayFalso.CLIENT_SECRET);
		assertThat(login.corpo()).as("corpo vazio").isEmpty();
	}

	// port: test_spec28_gateway.py::test_ca28_6_renova_antes_do_vencimento
	@ParameterizedTest(name = "ca13_10_renova validade {0}s a {1}s")
	@MethodSource("validades")
	void ca13_10_renova_a_60_s_do_fim_ou_a_20_por_cento_da_validade_se_ela_for_menor_que_5_min(int validade, int renovaEm) {
		gwFalso.validade = validade;
		assertThat(tokenDoGateway.obterToken()).isEqualTo(BEARER + "1");
		relogio.avancar(Duration.ofMillis(renovaEm * 1000L - 500));
		assertThat(tokenDoGateway.obterToken()).isEqualTo(BEARER + "1");
		assertThat(gwFalso.logins.get()).isEqualTo(1);
		relogio.avancar(Duration.ofSeconds(1));
		assertThat(tokenDoGateway.obterToken()).isEqualTo(BEARER + "2");
		assertThat(gwFalso.logins.get()).isEqualTo(2);
	}

	static Stream<Arguments> validades() {
		return Stream.of(Arguments.of(300, 240), Arguments.of(100, 80), Arguments.of(10, 8));
	}

	// port: test_spec28_gateway.py::test_ca28_6_login_com_erro_bloqueia_novos_logins_por_10s
	@Test
	void ca13_10_login_com_erro_bloqueia_novos_logins_por_10_s_e_grava_o_warning() {
		gwFalso.statusAuth = 503;
		var p1 = PedidosDaEmpresa.pedidoV1();
		var p2 = PedidosDaEmpresa.pedidoV1();
		var r1 = chamar(p1);
		var r2 = chamar(p2);
		assertThat(r1.erro()).isEqualTo("auth_5xx");
		assertThat(r2.erro()).isEqualTo("auth_5xx");
		assertThat(gwFalso.logins.get()).as("o segundo falha na hora, sem novo login").isEqualTo(1);
		assertThat(gwFalso.integracoes()).isEmpty();
		assertThat(log.linhas())
				.anyMatch(l -> l.equals("WARNING Gateway da empresa (127.0.0.1): login recusado ou sem resposta (auth_5xx): novos logins só daqui a 10 s"));
		relogio.avancar(Duration.ofMillis(10_500));
		gwFalso.statusAuth = 200;
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		assertThat(chamar(PedidosDaEmpresa.pedidoV1()).erro()).isNull();
		assertThat(gwFalso.logins.get()).isEqualTo(2);
	}

	// port: test_qa_spec28_ataques.py::test_ca28_6_token_vencido_com_login_fora_nao_usa_o_vencido, test_ca28_6_401_com_login_fora_falha_e_depois_nao_martela
	@Test
	void ca13_10_no_bloqueio_usa_o_token_antigo_que_ainda_vale_e_nunca_o_vencido() {
		gwFalso.validade = 100;
		assertThat(tokenDoGateway.obterToken()).isEqualTo(BEARER + "1");
		relogio.avancar(Duration.ofSeconds(85));
		gwFalso.statusAuth = 500;
		assertThat(tokenDoGateway.obterToken()).as("na faixa de renovação, com o login fora: usa o antigo, que ainda vale").isEqualTo(BEARER + "1");
		assertThat(gwFalso.logins.get()).isEqualTo(2);
		assertThat(tokenDoGateway.obterToken()).as("no bloqueio de 10 s não martela o /auth").isEqualTo(BEARER + "1");
		assertThat(gwFalso.logins.get()).isEqualTo(2);
		relogio.avancar(Duration.ofSeconds(16));
		// agora o antigo venceu (101 s > 100 s): nunca usa o vencido; passado o bloqueio, tenta e falha com o código do login
		assertThatThrownBy(() -> tokenDoGateway.obterToken()).isInstanceOf(ClienteDoGateway.Falha.class)
				.satisfies(e -> assertThat(((ClienteDoGateway.Falha) e).codigo()).isEqualTo("auth_5xx"));
	}

	// port: test_spec28_gateway.py::test_ca28_6_erros_do_auth
	@ParameterizedTest(name = "ca13_10_auth {0} -> {1}")
	@MethodSource("errosDoAuth")
	void ca13_10_erros_do_auth(int status, String codigo) {
		gwFalso.statusAuth = status;
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isEqualTo(codigo);
		assertThat(r.transporte()).isEqualTo("gateway");
		assertThat(gwFalso.integracoes()).isEmpty();
	}

	static Stream<Arguments> errosDoAuth() {
		return Stream.of(Arguments.of(401, "auth_4xx"), Arguments.of(403, "auth_4xx"), Arguments.of(500, "auth_5xx"), Arguments.of(502, "auth_5xx"),
				Arguments.of(302, "auth_fora_do_contrato"), Arguments.of(204, "auth_fora_do_contrato"));
	}

	// port: test_spec28_gateway.py::test_ca28_6_auth_fora_do_contrato, test_qa_spec28_ataques.py::test_ca28_6_auth_com_corpo_fora_do_contrato
	@ParameterizedTest(name = "ca13_10_auth_corpo #{index}")
	@ValueSource(strings = {"{\"token\":\"t\",\"segundosParaExpiracao\":0}", "{\"token\":\"t\",\"segundosParaExpiracao\":86401}",
			"{\"token\":\"t\",\"segundosParaExpiracao\":\"300\"}", "{\"token\":\"t\",\"segundosParaExpiracao\":true}",
			"{\"token\":\"t\",\"segundosParaExpiracao\":30.5}", "{\"token\":\"t\",\"segundosParaExpiracao\":300.0}", "{\"segundosParaExpiracao\":300}",
			"{\"token\":\"\",\"segundosParaExpiracao\":300}", "{\"token\":\"com espaço\",\"segundosParaExpiracao\":300}", "[1]", "nao json", "",
			"{\"token\":\"t\"}", "{\"token\":123,\"segundosParaExpiracao\":300}", "{\"token\":\"tab\\tx\",\"segundosParaExpiracao\":300}",
			"{\"token\":\"á\",\"segundosParaExpiracao\":300}"})
	void ca13_10_auth_com_corpo_fora_do_contrato(String corpo) {
		gwFalso.corpoAuth = corpo;
		assertThat(chamar(PedidosDaEmpresa.pedidoV1()).erro()).isEqualTo("auth_fora_do_contrato");
		assertThat(gwFalso.integracoes()).isEmpty();
	}

	@Test
	void ca13_10_token_no_limite_do_contrato_e_aceito() {
		gwFalso.corpoAuth = "{\"token\":\"" + "a".repeat(4096) + "\",\"segundosParaExpiracao\":86400}";
		assertThat(tokenDoGateway.obterToken()).hasSize(4096);
		tokenDoGateway.zerar();
		gwFalso.corpoAuth = "{\"token\":\"" + "a".repeat(4097) + "\",\"segundosParaExpiracao\":86400}";
		assertThatThrownBy(() -> tokenDoGateway.obterToken()).isInstanceOf(ClienteDoGateway.Falha.class);
	}

	// port: test_spec28_gateway.py::test_ca28_6_auth_sem_resposta_no_prazo
	@Test
	void ca13_10_auth_sem_resposta_no_prazo_da_auth_timeout() {
		gwFalso.atrasoAuthMs = 3000;
		assertThat(chamar(PedidosDaEmpresa.pedidoV1()).erro()).isEqualTo("auth_timeout");
	}

	// port: test_spec28_gateway.py::test_ca28_6_auth_sem_conexao
	@Test
	void ca13_10_auth_sem_conexao_da_auth_conexao() {
		gwFalso.parar();
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isEqualTo("auth_conexao");
		assertThat(r.httpStatus()).isNull();
	}

	// port: test_spec28_gateway.py::test_ca28_6_401_com_token_ja_renovado_por_outro_nao_invalida
	@Test
	void ca13_10_invalidar_so_vale_se_o_token_recusado_ainda_e_o_atual() {
		String atual = tokenDoGateway.obterToken();
		tokenDoGateway.invalidar("outro-token-antigo");
		assertThat(tokenDoGateway.obterToken()).isEqualTo(atual);
		assertThat(gwFalso.logins.get()).isEqualTo(1);
		tokenDoGateway.invalidar(atual);
		assertThat(tokenDoGateway.obterToken()).isEqualTo(BEARER + "2");
	}

	@Test
	void ca13_10_o_valido_ate_e_o_horario_do_clock_mais_a_validade_e_o_token_nunca_aparece() {
		assertThat(tokenDoGateway.tokenValidoAte()).isNull();
		gwFalso.validade = 600;
		tokenDoGateway.obterToken();
		String ate = tokenDoGateway.tokenValidoAte();
		assertThat(ate)
				.isEqualTo(java.time.LocalDateTime.ofInstant(relogio.instant().plusSeconds(600), br.com.confirmia.assistente.base.teste.RelogioDeTeste.ZONA)
						.format(java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss")));
		assertThat(ate).doesNotContain(BEARER);
	}

	// --- CA13.11 ---

	// port: test_spec28_gateway.py::test_ca28_6_401_renova_uma_vez_e_repete_o_mesmo_id_pedido
	@Test
	void ca13_11_o_401_invalida_faz_um_login_e_repete_uma_vez_com_o_mesmo_id_pedido() {
		gwFalso.proximoStatus(401);
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isNull();
		assertThat(r.silenciosa()).isTrue();
		assertThat(gwFalso.logins.get()).isEqualTo(2);
		var ints = gwFalso.integracoes();
		assertThat(ints).hasSize(2);
		assertThat(ints.get(0).envelope().get("idPedido")).isEqualTo(ints.get(1).envelope().get("idPedido"));
		assertThat(ints.get(0).requisicao().header("authorization")).isEqualTo("Bearer " + BEARER + "1");
		assertThat(ints.get(1).requisicao().header("authorization")).isEqualTo("Bearer " + BEARER + "2");
		assertThat(ints.get(0).requisicao().corpo()).as("o mesmo corpo cifrado nas duas").isEqualTo(ints.get(1).requisicao().corpo());
	}

	@Test
	void ca13_11_o_envio_vai_com_payload_content_type_e_bearer() throws Exception {
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		chamar(PedidosDaEmpresa.pedidoV1());
		var req = gwFalso.integracoes().getFirst().requisicao();
		assertThat(req.metodo()).isEqualTo("POST");
		assertThat(req.caminho()).isEqualTo(GatewayFalso.BASE + "/integracao");
		assertThat(req.header("content-type")).isEqualTo("application/json");
		assertThat(req.header("authorization")).isEqualTo("Bearer " + BEARER + "1");
		var corpo = Oraculo13a.JSON.readTree(req.corpo());
		assertThat(List.copyOf(corpo.propertyNames())).containsExactly("payload");
		assertThat(req.texto()).startsWith("{\"payload\": \"").doesNotContain("idPedido");
	}

	// port: test_spec28_gateway.py::test_ca28_6_segundo_401_e_falha
	@Test
	void ca13_11_o_segundo_401_da_http_4xx_401() {
		gwFalso.proximoStatus(401, 401);
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isEqualTo("http_4xx");
		assertThat(r.httpStatus()).isEqualTo(401);
		assertThat(gwFalso.logins.get()).isEqualTo(2);
		assertThat(gwFalso.integracoes()).hasSize(2);
	}

	// port: test_qa_spec28_ataques.py::test_ca28_6_401_em_vinte_pedidos_simultaneos_faz_um_login_so
	@Test
	void ca13_11_20_pedidos_simultaneos_com_401_fazem_um_login_so() throws Exception {
		assertThat(tokenDoGateway.obterToken()).isEqualTo(BEARER + "1");
		gwFalso.atrasoAuthMs = 100;
		// com o banco em um pool de 1 conexão, os 20 pedidos saem em fila: o primeiro 401 espera os 20 chegarem, senão os últimos já pegariam o Bearer 2
		gwFalso.recusasAntesDoPrimeiro401 = 20;
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		// o gateway só aceita o Bearer 2: os 20 pedidos que saíram com o Bearer 1 levam 401 e dividem UM login
		gwFalso.bearerAceito = BEARER + "2";
		var futuros = new ArrayList<CompletableFuture<ContratoDaResposta.Resultado>>();
		for (int i = 0; i < 20; i++) {
			futuros.add(chamarEmSegundoPlano(PedidosDaEmpresa.pedidoV1(), 100 + i));
		}
		for (var f : futuros) {
			assertThat(esperarResultado(f).erro()).isNull();
		}
		assertThat(gwFalso.logins.get()).as("o do início mais um só").isEqualTo(2);
		assertThat(gwFalso.integracoesRecusadas.get()).isEqualTo(20);
		assertThat(gwFalso.integracoes()).hasSize(20);
	}

	// port: test_spec28_gateway.py::test_ca28_13_connect_error_repete_uma_vez_com_o_mesmo_id
	@Test
	void ca13_11_connect_error_no_integracao_repete_uma_vez_depois_de_5_s() {
		gwFalso.aposAuth = gwFalso::parar;
		esperaDaNovaTentativa.aoEsperar = gwFalso::religar;
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isNull();
		assertThat(esperaDaNovaTentativa.pedidas()).containsExactly(Duration.ofSeconds(5));
		assertThat(gwFalso.integracoes()).hasSize(1);
		assertThat(gwFalso.logins.get()).isEqualTo(1);
	}

	@Test
	void ca13_11_o_segundo_connect_error_da_conexao() {
		gwFalso.aposAuth = gwFalso::parar;
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isEqualTo("conexao");
		assertThat(esperaDaNovaTentativa.pedidas()).containsExactly(Duration.ofSeconds(5));
		assertThat(gwFalso.integracoes()).isEmpty();
	}

	@SuppressWarnings("unused")
	private static final Map<String, Object> NADA = Map.of();
	@SuppressWarnings("unused")
	private static final Set<String> VAZIO = Set.of();
}
