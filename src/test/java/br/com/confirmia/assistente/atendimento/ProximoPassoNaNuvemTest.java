package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.atendimento.painel.infra.ConsultaDoPainel;
import tools.jackson.databind.JsonNode;

/**
 * CAV.15 e CAV.16 (spec "Atendimento que vende", fatia VP, D13), de ponta a ponta com a IA na nuvem (Anthropic falsa) e a chave ligada: a decisão
 * {@code transferir} + {@code pre_agendamento} + {@code proximo_passo} grava o resumo com o {@code wa_msg_id} da última mensagem do contato, avisa o grupo
 * interno com as três linhas e leva o resumo ao detalhe da conversa; o mesmo pedido reprocessado não duplica nada; a resposta fora do contrato não grava.
 */
@TestPropertySource(properties = "assistente.proximo-passo.ativo=true")
@Timeout(240)
class ProximoPassoNaNuvemTest extends BaseDaNuvem {

	private static final String CONFIGURADA = "Já anotei tudo e a nossa recepção confirma com você.";

	@Autowired
	ProximosPassos proximosPassos;
	@Autowired
	ConsultaDoPainel consulta;
	@Autowired
	EntregaDaResposta entrega;

	private static Map<String, Object> decisao(Object proximoPasso, String acao, String motivo) {
		var m = new LinkedHashMap<String, Object>();
		m.put("acao", acao);
		m.put("motivo", motivo);
		m.put("mensagem_cliente", "Já passo para a equipe confirmar o horário.");
		if (proximoPasso != null) {
			m.put("proximo_passo", proximoPasso);
		}
		return m;
	}

	private static Map<String, Object> resumo() {
		var r = new LinkedHashMap<String, Object>();
		r.put("nome", "Maria");
		r.put("procedimento", "limpeza de pele");
		r.put("preferencia_horario", "terça à tarde");
		return r;
	}

	private long preparar(Nuvem... respostas) {
		config(numA, "modo", "ia_primeiro", "grupo_interno_jid", GRUPO_INTERNO, "mensagem_transferencia", CONFIGURADA);
		PonteDasFalsas.nuvemRoteiro(respostas);
		cicloCom("quero marcar uma limpeza de pele, terça à tarde. Meu nome é Maria", "Maria");
		return conversaId(numA, CLI);
	}

	private List<String> aoGrupo() {
		return envios().stream().filter(e -> e.number().equals(GRUPO_INTERNO)).map(Enviado::text).toList();
	}

	private Object resumoDaUltimaTransferencia(long c) {
		var json = jdbc.sql("SELECT dados_json FROM atendimento_evento WHERE conversa_id = ? AND para = 'humano' ORDER BY id DESC LIMIT 1").param(c)
				.query(String.class).single();
		return br.com.confirmia.assistente.base.json.JsonDoPythonLido.ler(json) instanceof Map<?, ?> m ? m.get("proximo_passo") : null;
	}

	private long linhasDe(String sql, Object... params) {
		return jdbc.sql(sql).params(params).query(Long.class).single();
	}

	@Test
	void cav15_1_decidir_com_pre_agendamento_grava_o_resumo_avisa_o_grupo_e_leva_o_resumo_ao_detalhe() {
		long c = preparar(Nuvem.decidir(decisao(resumo(), "transferir", "pre_agendamento")));
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		assertThat(enviadasAo(CLI)).as("CAAJ.1: a mensagem configurada vai ao cliente, não a que a IA escreveu").containsExactly(CONFIGURADA);

		var linha = jdbc.sql(
				"SELECT wa_msg_id, nome, procedimento, preferencia_horario, situacao, inicio, evento_id, numero_id FROM proximo_passo WHERE conversa_id = ?")
				.param(c).query().singleRow();
		String ultimaDoContato = jdbc.sql("SELECT wa_msg_id FROM mensagem WHERE conversa_id = ? AND papel = 'user' ORDER BY id DESC LIMIT 1").param(c)
				.query(String.class).single();
		assertThat(ultimaDoContato).isNotBlank();
		assertThat(linha.get("wa_msg_id")).as("o wa_msg_id da última mensagem do contato (garantia 6)").isEqualTo(ultimaDoContato);
		assertThat(linha).containsEntry("nome", "Maria").containsEntry("procedimento", "limpeza de pele")
				.containsEntry("preferencia_horario", "terça à tarde").containsEntry("situacao", "pre_agendado");
		assertThat(linha.get("inicio")).isNull();
		assertThat(linha.get("evento_id")).isNull();
		assertThat(((Number) linha.get("numero_id")).longValue()).isEqualTo(numA);

		assertThat(aoGrupo()).hasSize(1);
		String aviso = aoGrupo().getFirst();
		assertThat(aviso).contains("Motivo: pré-agendamento: a cliente quer marcar\n")
				.contains("\n📅 Quer marcar: limpeza de pele\nNome: Maria\nPrefere: terça à tarde").doesNotContain("Última mensagem"); // VE (D12): o aviso de pre_agendamento não leva o que o contato escreveu

		Map<String, Object> detalhe = consulta.detalhe(c, 50).orElseThrow();
		@SuppressWarnings("unchecked")
		var eventos = (List<Map<String, Object>>) detalhe.get("eventos");
		var transferencia = eventos.stream().filter(e -> "estado_alterado".equals(e.get("tipo")) && "humano".equals(e.get("para"))).findFirst().orElseThrow();
		assertThat(transferencia.get("origem")).isEqualTo("sistema");
		@SuppressWarnings("unchecked")
		var dados = (Map<String, Object>) transferencia.get("dados");
		assertThat(dados).containsEntry("motivo", "pre_agendamento");
		assertThat(dados.get("proximo_passo")).isEqualTo(Map.of("nome", "Maria", "procedimento", "limpeza de pele", "preferencia_horario", "terça à tarde"));
	}

	@Test
	void vp_motivo_livre_da_ia_com_o_resumo_transfere_grava_e_avisa_como_pre_agendamento() {
		long c = preparar(Nuvem.decidir(decisao(resumo(), "transferir", "cliente quer marcar limpeza, tem horário na terça")));
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("pre_agendamento");
		assertThat(linhasDe("SELECT count(*) FROM proximo_passo WHERE conversa_id = ?", c)).isEqualTo(1);
		assertThat(aoGrupo().getFirst()).contains("Quer marcar: limpeza de pele");
	}

	@Test
	void d12_5_o_evento_guarda_so_a_referencia_e_depois_do_expurgo_nenhuma_tabela_tem_o_texto_do_resumo() {
		var r = resumo();
		r.put("procedimento", "PROCEDIMENTO-UNICO-XPTO");
		long c = preparar(Nuvem.decidir(decisao(r, "transferir", "pre_agendamento")));
		assertThat(linhasDe("SELECT count(*) FROM atendimento_evento WHERE conversa_id = ? AND dados_json::text LIKE '%PROCEDIMENTO-UNICO-XPTO%'", c))
				.as("o evento não copia o texto do resumo").isZero();
		assertThat(aoGrupo().getFirst()).contains("Quer marcar: PROCEDIMENTO-UNICO-XPTO");

		retencao.expurgar(java.time.LocalDateTime.now().plusDays(1000));
		assertThat(linhasDe("SELECT count(*) FROM proximo_passo")).isZero();
		var colunas = jdbc.sql("SELECT table_name, column_name FROM information_schema.columns WHERE table_schema = 'public' "
				+ "AND data_type IN ('text', 'character varying', 'jsonb', 'json')").query().listOfRows();
		for (var col : colunas) {
			long n = linhasDe("SELECT count(*) FROM \"" + col.get("table_name") + "\" WHERE \"" + col.get("column_name") + "\"::text LIKE ?",
					"%PROCEDIMENTO-UNICO-XPTO%");
			assertThat(n).as(col.get("table_name") + "." + col.get("column_name")).isZero();
		}
		@SuppressWarnings("unchecked")
		var eventos = (List<Map<String, Object>>) consulta.detalhe(c, 50).orElseThrow().get("eventos");
		assertThat(eventos.toString()).as("o detalhe sem a tabela só mostra o rótulo").doesNotContain("PROCEDIMENTO-UNICO-XPTO");
	}

	@Test
	void cav15_2_o_mesmo_pedido_reprocessado_nao_cria_segunda_linha_nem_segundo_aviso() {
		long c = preparar(Nuvem.decidir(decisao(resumo(), "transferir", "pre_agendamento")));
		assertThat(aoGrupo()).hasSize(1);
		long pedido = jdbc.sql("SELECT id FROM atendimento_pedido WHERE conversa_id = ? AND modo = 'real'").param(c).query(Long.class).single();
		var corpoDaDecisao = decisao(resumo(), "transferir", "pre_agendamento");
		corpoDaDecisao.put("pedido_id", "x");
		var resultado = ContratoDaResposta.validarComProximoPasso(corpoDaDecisao, "x");
		assertThat(resultado.proximoPasso()).isNotNull();

		// 1) o pedido entregue outra vez com a conversa já em humano: descartado, nada acontece
		assertThat(entrega.entregar(pedido, resultado, c, numA, CLI)).isFalse();
		// 2) a conversa de volta à IA (painel) e o mesmo pedido entregue de novo: a conversa passa, mas a linha é a mesma e a equipe não é reavisada
		jdbc.sql("UPDATE atendimento_conversa SET estado = 'ia' WHERE conversa_id = ?").param(c).update();
		assertThat(entrega.entregar(pedido, resultado, c, numA, CLI)).as("a transferência é nova: a equipe é avisada").isTrue();
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");

		assertThat(linhasDe("SELECT count(*) FROM proximo_passo WHERE conversa_id = ?", c)).as("a mesma linha, sem segunda").isEqualTo(1);
		assertThat(aoGrupo()).as("entregar só devolve true (o aviso é de quem chama); nenhum aviso a mais aqui").hasSize(1);
		assertThat(resumoDaUltimaTransferencia(c)).as("a nova transferência não traz o resumo: o aviso dela não repete o antigo").isNull();
	}

	@Test
	void cav16_11_campo_faltando_ou_acima_de_120_e_fora_do_contrato_e_nada_e_gravado() {
		var faltando = resumo();
		faltando.remove("preferencia_horario");
		var comprido = resumo();
		comprido.put("nome", "M".repeat(121));
		config(numA, "modo", "ia_primeiro", "grupo_interno_jid", GRUPO_INTERNO);
		PonteDasFalsas.nuvemPadrao(Nuvem.decidir(decisao(faltando, "transferir", "pre_agendamento")));
		cicloCom("quero marcar");
		long c = conversaId(numA, CLI);
		assertThat(pedidoUnico().get("erro")).isEqualTo("fora_do_contrato");
		assertThat(linhasDe("SELECT count(*) FROM proximo_passo")).isZero();
		assertThat(enviadasAo(CLI)).as("nada ao cliente na resposta fora do contrato").isEmpty();

		PonteDasFalsas.nuvemPadrao(Nuvem.decidir(decisao(comprido, "transferir", "pre_agendamento")));
		cicloCom("quero marcar, sim");
		assertThat(pedidos().stream().filter(p -> "fora_do_contrato".equals(p.get("erro"))).count()).as("os dois pedidos, fora do contrato").isEqualTo(2);
		assertThat(linhasDe("SELECT count(*) FROM proximo_passo")).isZero();
		assertThat(linhasDe("SELECT count(*) FROM atendimento_evento WHERE conversa_id = ? AND dados_json::text LIKE '%proximo_passo%'", c)).isZero();
	}

	@Test
	void cav16_12_proximo_passo_com_responder_e_fora_do_contrato_e_nada_e_gravado() {
		var m = new LinkedHashMap<String, Object>();
		m.put("acao", "responder");
		m.put("mensagens", List.of("Oi!"));
		m.put("proximo_passo", resumo());
		config(numA, "modo", "ia_primeiro");
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(m));
		cicloCom("oi");
		assertThat(pedidoUnico().get("erro")).isEqualTo("fora_do_contrato");
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(linhasDe("SELECT count(*) FROM proximo_passo")).isZero();
	}

	@Test
	void cav15_3_com_a_chave_ligada_a_ferramenta_ganha_proximo_passo_opcional_que_proibe_saude_e_o_resto_e_o_golden() {
		JsonNode caso = Oraculo12b.linhas("parametros").stream().filter(c -> c.get("nome").asString().equals("integracao_base")).findFirst().orElseThrow();
		config(numA, "modo", "sombra", "ia_instrucoes", caso.get("config").get("ia_instrucoes").asString(), "ia_base",
				caso.get("config").get("ia_base").asString());
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("x"));
		cicloCom("oi, quero ver meu pedido");
		JsonNode corpo = PonteDasFalsas.nuvemPedidos().getFirst().json();
		JsonNode decidir = null;
		for (JsonNode ferramenta : corpo.path("tools")) {
			if ("decidir".equals(ferramenta.path("name").asString())) {
				decidir = ferramenta;
			}
		}
		assertThat(decidir).isNotNull();
		JsonNode campo = decidir.path("input_schema").path("properties").path("proximo_passo");
		assertThat(campo.path("type").asString()).isEqualTo("object");
		assertThat(campo.path("required").toString()).contains("nome", "procedimento", "preferencia_horario");
		assertThat(campo.path("properties").path("nome").path("maxLength").asInt()).isEqualTo(120);
		assertThat(campo.path("description").asString()).as("D12.2: a descrição do campo proíbe dado de saúde").contains("saúde");
		assertThat(decidir.path("input_schema").path("required").toString()).as("opcional: nunca obrigatório").doesNotContain("proximo_passo");
		var semCampo = (tools.jackson.databind.node.ObjectNode) corpo.deepCopy();
		for (JsonNode ferramenta : semCampo.path("tools")) {
			if (ferramenta.path("input_schema").path("properties") instanceof tools.jackson.databind.node.ObjectNode objeto) {
				objeto.remove("proximo_passo");
			}
		}
		assertThat(Oraculo12b.JSON.writeValueAsString(semCampo)).isEqualTo(Oraculo12b.JSON.writeValueAsString(caso.get("parametros")));
	}
}
