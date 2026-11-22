package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;

/** CA13.29 e CA13.36 em unidade: o pedido de teste (v1 e v2), o envelope do comando e o {@code _decidir}. */
class EnvelopeEPedidoDeTesteTest {

	private static final ZoneId ZONA = ZoneId.of("America/Sao_Paulo");
	private static final Clock RELOGIO = Clock.fixed(Instant.parse("2026-10-16T17:30:00Z"), ZONA);
	private final PedidoDeTeste pedido = new PedidoDeTeste(RELOGIO);

	// port: test_spec17_integracao.py::test_ca17_3_pedido_valido_em_sombra_com_cabecalhos_e_sem_gravar (pedido.de_teste)
	@Test
	void ca13_29_o_pedido_de_teste_v1_e_em_sombra_sem_dado_de_cliente() {
		var p = pedido.deTeste("id-1");
		assertThat(p.keySet()).containsExactly("versao", "pedido_id", "modo", "enviado_em", "conversa", "atendente", "cliente", "contexto", "mensagens",
				"novas_a_partir_de");
		assertThat(p.get("versao")).isEqualTo(1);
		assertThat(p.get("modo")).isEqualTo("sombra");
		assertThat(p.get("enviado_em")).isEqualTo("2026-10-16T14:30:00-03:00");
		assertThat(p.get("conversa")).isEqualTo(Map.of("id", "teste-painel", "canal", "whatsapp"));
		assertThat(((List<?>) p.get("mensagens"))).hasSize(1);
		assertThat(pedido.deTeste("id-2").get("pedido_id")).isEqualTo("id-2");
	}

	@Test
	void ca13_31_o_envelope_de_teste_v2_tem_os_ids_de_teste() {
		var e = pedido.envelopeDeTeste("id-9");
		assertThat(e.keySet()).containsExactly("versao", "acao", "idPedido", "modo", "enviadoEm", "conversaId", "numeroColaborador", "nomeColaborador",
				"numeroRemetente", "mensagem", "dentroDoHorario", "fuso", "historico", "novasAPartirDe");
		assertThat(e.get("numeroColaborador")).isEqualTo("5500000000001");
		assertThat(e.get("numeroRemetente")).isEqualTo("5500000000000");
		assertThat(e.get("modo")).isEqualTo("sombra");
	}

	private static Map<String, Object> comando() {
		var c = new LinkedHashMap<String, Object>();
		c.put("id_pedido", "ped-1");
		c.put("remetente", "554299990011");
		c.put("tipo", "texto");
		return c;
	}

	// port: test_nono_digito_empresa.py::test_nono_comando_numero / test_nono_comando_remetente_de_13_e_estrangeiro_nao_mudam
	@Test
	void ca13_36_o_envelope_do_comando_na_ordem_com_os_telefones_pelo_telefone_para_empresa() {
		var e = EnvelopeDoComando.montar(comando(), "554299990000", "Zé", "oi ção 日本 😀", 1_760_000_000L, "America/Sao_Paulo", RELOGIO);
		assertThat(e.keySet()).containsExactly("versao", "acao", "idPedido", "numeroRemetente", "numeroComandos", "nome", "mensagem", "tipo", "enviadaEm",
				"fuso");
		assertThat(e.get("numeroRemetente")).as("12 dígitos ganham o nono").isEqualTo("5542999990011");
		assertThat(e.get("numeroComandos")).isEqualTo("5542999990000");
		assertThat(e.get("mensagem")).isEqualTo("oi ção 日本 😀");
		assertThat(e.get("enviadaEm")).isEqualTo("2025-10-09T05:53:20-03:00");
	}

	// port: test_nono_digito_empresa.py::test_nono_comando_sem_telefone_do_numero_nao_tem_numero / test_nono_comando_remetente_none_nao_explode
	@Test
	void ca13_36_sem_telefone_sem_numero_comandos_sem_nome_sem_nome_e_remetente_nulo_nao_explode() {
		var e = EnvelopeDoComando.montar(comando(), null, "", "oi", null, "America/Sao_Paulo", RELOGIO);
		assertThat(e).doesNotContainKeys("numeroComandos", "nome");
		var semRemetente = comando();
		semRemetente.put("remetente", null);
		assertThat(EnvelopeDoComando.montar(semRemetente, "5500000000021", null, "oi", null, "x", RELOGIO).get("numeroRemetente")).isEqualTo("");
	}

	@Test
	void ca13_36_o_enviada_em_cai_em_agora_se_o_timestamp_falta_ou_e_invalido() {
		String agora = "2026-10-16T14:30:00-03:00";
		for (Object invalido : new Object[] { null, true, "123", 1.5, BigInteger.TWO.pow(80), Long.MAX_VALUE, -62_135_596_801L - 86400L * 365 * 100 }) {
			assertThat(EnvelopeDoComando.enviadaEm(invalido, RELOGIO)).as(String.valueOf(invalido)).isEqualTo(agora);
		}
		assertThat(EnvelopeDoComando.enviadaEm(0L, RELOGIO)).isEqualTo("1969-12-31T21:00:00-03:00");
	}

	@Test
	void ca13_37_decidir_cada_resultado() {
		assertThat(ComandosDoColaborador.decidir(resultado("responder", List.of("a", "b"), null, null, null, null)))
			.isEqualTo(new ComandosDoColaborador.Decisao("responder", List.of("a", "b")));
		assertThat(ComandosDoColaborador.decidir(resultado("transferir", null, "m", "Mensagem", null, null)).mensagens()).containsExactly("Mensagem");
		assertThat(ComandosDoColaborador.decidir(resultado("transferir", null, "m", null, null, null)).mensagens()).isEmpty();
		assertThat(ComandosDoColaborador.decidir(resultado("nao_responder", null, "m", null, null, null)))
			.isEqualTo(new ComandosDoColaborador.Decisao("nao_responder", List.of()));
		assertThat(ComandosDoColaborador.decidir(resultado(null, null, null, null, "http_5xx", null)).desfecho()).isEqualTo("falha");
		assertThat(ComandosDoColaborador.decidir(resultado(null, null, null, null, null, null)).desfecho()).as("sem ação e sem erro").isEqualTo("falha");
		for (String silencioso : List.of("NAO_ASSOCIADO", "FALHA_CADASTRO")) {
			var d = ComandosDoColaborador.decidir(resultado(null, null, null, null, null, silencioso));
			assertThat(d).isEqualTo(new ComandosDoColaborador.Decisao("nao_liberado", List.of(ComandosDoColaborador.NAO_LIBERADO)));
		}
		assertThat(ComandosDoColaborador.decidir(resultado(null, null, null, null, "falha_ia", "NAO_ASSOCIADO")).desfecho()).isEqualTo("falha");
	}

	private static Resultado resultado(String acao, List<String> mensagens, String motivo, String cliente, String erro, String gatewayStatus) {
		return new Resultado(acao, mensagens, motivo, cliente, erro, null, 0, null, "gateway", null, gatewayStatus, null, null, false);
	}
}
