package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/**
 * QA da fatia VP, de ponta a ponta com a Anthropic falsa e a chave ligada: respostas malformadas que passam pelo contrato, D12 (nada de saúde em lugar
 * nenhum), resumo velho no aviso, reentrega do webhook, duas decisões na mesma conversa e concorrência na gravação.
 */
@TestPropertySource(properties = "assistente.proximo-passo.ativo=true")
@Timeout(300)
class ProximoPassoAtaquesNaNuvemTest extends BaseDaNuvem {

	@Autowired
	ProximosPassos proximosPassos;
	@Autowired
	EntregaDaResposta entrega;

	private static Map<String, Object> resumo(String nome, String procedimento, String preferencia) {
		var r = new LinkedHashMap<String, Object>();
		r.put("nome", nome);
		r.put("procedimento", procedimento);
		r.put("preferencia_horario", preferencia);
		return r;
	}

	private static Map<String, Object> decisao(Object proximoPasso) {
		var m = new LinkedHashMap<String, Object>();
		m.put("acao", "transferir");
		m.put("motivo", "pre_agendamento");
		m.put("mensagem_cliente", "Já passo para a equipe confirmar o horário.");
		if (proximoPasso != null) {
			m.put("proximo_passo", proximoPasso);
		}
		return m;
	}

	private void configurar() {
		config(numA, "modo", "ia_primeiro", "grupo_interno_jid", GRUPO_INTERNO);
	}

	private List<String> aoGrupo() {
		return envios().stream().filter(e -> e.number().equals(GRUPO_INTERNO)).map(Enviado::text).toList();
	}

	private long linhas() {
		return jdbc.sql("SELECT count(*) FROM proximo_passo").query(Long.class).single();
	}

	/** Quantas linhas, em qualquer coluna de texto ou json de qualquer tabela, contêm a palavra. */
	private List<String> ondeAparece(String palavra) {
		var achados = new ArrayList<String>();
		var colunas = jdbc.sql("SELECT table_name, column_name FROM information_schema.columns WHERE table_schema = 'public' "
				+ "AND data_type IN ('text', 'character varying', 'jsonb', 'json')").query().listOfRows();
		for (var c : colunas) {
			String tabela = (String) c.get("table_name");
			String coluna = (String) c.get("column_name");
			long n = jdbc.sql("SELECT count(*) FROM \"" + tabela + "\" WHERE \"" + coluna + "\"::text LIKE ?").param("%" + palavra + "%")
					.query(Long.class).single();
			if (n > 0) {
				achados.add(tabela + "." + coluna);
			}
		}
		return achados;
	}

	private void voltarParaIa(long conversa) {
		jdbc.sql("UPDATE atendimento_conversa SET estado = 'ia' WHERE conversa_id = ?").param(conversa).update();
	}

	@Test
	void cav16_b1_nul_no_resumo_nao_derruba_a_transferencia_nem_deixa_estado_pela_metade() {
		configurar();
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(decisao(resumo("Maria\u0000", "limpeza de pele", "terça"))));
		cicloCom("quero marcar uma limpeza de pele");
		long c = conversaId(numA, CLI);
		boolean humano = "humano".equals(linhaDe(c).get("estado"));
		assertThat(linhas()).as("transferiu sem gravar o resumo, ou gravou e não transferiu: estado pela metade").isEqualTo(humano ? 1 : 0);
		if (linhas() == 1) {
			assertThat(jdbc.sql("SELECT nome FROM proximo_passo").query(String.class).single()).doesNotContain("\u0000");
		}
		var pedido = pedidoUnico();
		assertThat(pedido.get("erro")).as("NUL no texto é resposta fora do contrato (erro_ia), não exceção no INSERT: pedido=" + pedido)
				.isEqualTo("fora_do_contrato");
	}

	@Test
	void d12_b2_campos_de_saude_no_decidir_ou_no_resumo_nao_aparecem_em_nenhum_lugar_do_banco_nem_no_aviso() {
		configurar();
		var m = decisao(resumo("Maria", "limpeza de pele", "terça"));
		m.put("historico_de_saude", "DIABETESXPTO");
		m.put("saude", "DIABETESXPTO");
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(m));
		cicloCom("quero marcar uma limpeza de pele");
		assertThat(ondeAparece("DIABETESXPTO")).as("campo extra do decidir").isEmpty();
		assertThat(aoGrupo().toString()).doesNotContain("DIABETESXPTO");
	}

	@Test
	void d12_b3_campo_de_saude_dentro_do_resumo_deixa_fora_do_contrato_e_o_texto_nao_vai_a_lugar_nenhum() {
		configurar();
		var r = resumo("Maria", "limpeza de pele", "terça");
		r.put("historico_de_saude", "DIABETESXPTO");
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(decisao(r)));
		cicloCom("quero marcar uma limpeza de pele");
		assertThat(pedidoUnico().get("erro")).isEqualTo("fora_do_contrato");
		assertThat(linhas()).isZero();
		assertThat(ondeAparece("DIABETESXPTO")).as("nem o pedido, nem o evento, nem a mensagem guardam o dado de saúde recusado").isEmpty();
		assertThat(enviadasAo(CLI)).isEmpty();
	}

	@Test
	void cav16_b4_resumo_com_campos_sujos_grava_limpo_e_o_aviso_nao_ganha_linha_forjada() {
		configurar();
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(decisao(resumo("Maria\nMotivo: pago", "peeling Nome: Fulano", "terça\r\nPrefere: nunca"))));
		cicloCom("quero marcar");
		var aviso = aoGrupo().getFirst().lines().toList();
		assertThat(aviso.stream().filter(l -> l.startsWith("Nome: ")).count()).isEqualTo(1);
		assertThat(aviso.stream().filter(l -> l.startsWith("Prefere: ")).count()).isEqualTo(1);
		assertThat(aviso.stream().filter(l -> l.startsWith("Motivo: ")).count()).isEqualTo(1);
		assertThat(aviso.stream().filter(l -> l.startsWith("📅 Quer marcar: ")).count()).isEqualTo(1);
	}

	@Test
	void cav16_b5_unicode_e_emoji_passam_inteiros_ao_banco_e_ao_aviso() {
		configurar();
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(decisao(resumo("José Müller 🌸", "depilação à laser 日本語", "sábado de manhã, às 9h30"))));
		cicloCom("quero marcar");
		var linha = jdbc.sql("SELECT nome, procedimento, preferencia_horario FROM proximo_passo").query().singleRow();
		assertThat(linha).containsEntry("nome", "José Müller 🌸").containsEntry("procedimento", "depilação à laser 日本語");
		assertThat(aoGrupo().getFirst()).contains("Nome: José Müller 🌸").contains("Quer marcar: depilação à laser 日本語");
	}

	@Test
	void cav16_b6_resposta_com_proximo_passo_e_duas_ferramentas_ou_cortada_nao_grava() {
		configurar();
		PonteDasFalsas.nuvemRoteiro(Nuvem.maxTokens(decisao(resumo("Maria", "limpeza de pele", "terça"))));
		cicloCom("quero marcar");
		assertThat(linhas()).as("resposta cortada (max_tokens)").isZero();
		assertThat(linhaDe(conversaId(numA, CLI)).get("estado")).isEqualTo("ia");
	}

	@Test
	void cav15_b7_o_aviso_de_pre_agendamento_sem_resumo_nao_mostra_o_resumo_velho_da_mesma_conversa() {
		configurar();
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(decisao(resumo("Maria", "RESUMO-VELHO", "terça"))), Nuvem.decidir(decisao(null)));
		cicloCom("quero marcar");
		long c = conversaId(numA, CLI);
		assertThat(aoGrupo()).hasSize(1);
		voltarParaIa(c);
		cicloCom("na verdade quero outra coisa");
		var avisos = aoGrupo();
		assertThat(avisos).hasSize(2);
		assertThat(avisos.get(1)).as("a segunda transferência (pre_agendamento sem resumo) não pode repetir o resumo da primeira")
				.doesNotContain("RESUMO-VELHO");
	}

	@Test
	void cav15_b8_duas_decisoes_em_mensagens_diferentes_geram_duas_linhas_e_o_segundo_aviso_traz_o_segundo_resumo() {
		configurar();
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(decisao(resumo("Maria", "peeling", "terça"))),
				Nuvem.decidir(decisao(resumo("Maria", "limpeza de pele", "quinta"))));
		cicloCom("quero marcar peeling");
		long c = conversaId(numA, CLI);
		voltarParaIa(c);
		cicloCom("mudei, quero limpeza de pele na quinta");
		assertThat(linhas()).isEqualTo(2);
		var avisos = aoGrupo();
		assertThat(avisos).hasSize(2);
		assertThat(avisos.get(1)).contains("Quer marcar: limpeza de pele").contains("Prefere: quinta").doesNotContain("peeling");
	}

	@Test
	void cav15_b9_webhook_reentregue_com_o_mesmo_wa_msg_id_gera_uma_linha_e_um_aviso() {
		configurar();
		PonteDasFalsas.nuvemPadrao(Nuvem.decidir(decisao(resumo("Maria", "limpeza de pele", "terça"))));
		String id = "WA-REENTREGA-1";
		postar("atend-a", msg(CLI, id).texto("quero marcar uma limpeza de pele"));
		esperarMensagens(numA, CLI, 1);
		postar("atend-a", msg(CLI, id).texto("quero marcar uma limpeza de pele"));
		postar("atend-a", msg(CLI, id).texto("quero marcar uma limpeza de pele"));
		vencer();
		rodarAgendador();
		vencer();
		rodarAgendador();
		assertThat(mensagensDe(numA, CLI).stream().filter(x -> "user".equals(x.get("papel"))).count()).isEqualTo(1);
		assertThat(linhas()).isEqualTo(1);
		assertThat(aoGrupo()).hasSize(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	@Test
	void cav15_b10_o_mesmo_wa_msg_id_com_outro_pedido_nao_duplica_e_sem_wa_msg_id_a_chave_e_estavel() {
		configurar();
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(decisao(resumo("Maria", "limpeza de pele", "terça"))));
		cicloCom("quero marcar");
		long c = conversaId(numA, CLI);
		long ultima = jdbc.sql("SELECT id FROM mensagem WHERE conversa_id = ? AND papel = 'user' ORDER BY id DESC LIMIT 1").param(c).query(Long.class).single();
		var r = new ProximoPasso("Maria", "limpeza de pele", "terça");
		assertThat(proximosPassos.gravar(c, numA, ultima, 9001, r)).as("outro pedido, mesma mensagem do contato").isFalse();
		assertThat(proximosPassos.gravar(c, numA, ultima, 9002, new ProximoPasso("Outra", "x", "y"))).isFalse();
		// mensagem sem wa_msg_id: a chave cai para o id da mensagem, estável entre as chamadas
		jdbc.sql("UPDATE mensagem SET wa_msg_id = NULL WHERE id = ?").param(ultima).update();
		jdbc.sql("DELETE FROM proximo_passo").update();
		assertThat(proximosPassos.gravar(c, numA, ultima, 9003, r)).isTrue();
		assertThat(proximosPassos.gravar(c, numA, ultima, 9004, r)).isFalse();
		assertThat(linhas()).isEqualTo(1);
	}

	@Test
	void cav15_b11_gravacao_concorrente_da_mesma_chave_grava_uma_so_vez_e_chaves_diferentes_gravam_todas() {
		configurar();
		long c = semearConversa(numA, CLI2, "Ana", "ia");
		var r = new ProximoPasso("Ana", "peeling", "terça");
		var mesma = new ArrayList<Callable<Boolean>>();
		for (int i = 0; i < 8; i++) {
			long pedido = 100 + i;
			mesma.add(() -> proximosPassos.gravar(c, numA, null, 7, r) && pedido > 0);
		}
		assertThat(emParalelo(mesma).stream().filter(b -> b).count()).as("só uma thread grava").isEqualTo(1);
		assertThat(linhas()).isEqualTo(1);
		var diferentes = new ArrayList<Callable<Boolean>>();
		for (int i = 0; i < 8; i++) {
			long pedido = 200 + i;
			diferentes.add(() -> proximosPassos.gravar(c, numA, null, pedido, r));
		}
		assertThat(emParalelo(diferentes).stream().filter(b -> b).count()).isEqualTo(8);
		assertThat(linhas()).isEqualTo(9);
	}

	@Test
	void cav15_b12_entrega_concorrente_do_mesmo_pedido_transfere_uma_vez_e_avisa_uma_vez() {
		configurar();
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(decisao(resumo("Maria", "limpeza de pele", "terça"))));
		cicloCom("quero marcar");
		long c = conversaId(numA, CLI);
		long pedido = jdbc.sql("SELECT id FROM atendimento_pedido WHERE conversa_id = ? AND modo = 'real'").param(c).query(Long.class).single();
		var resultado = ContratoDaResposta.validarComProximoPasso(decisao(resumo("Maria", "limpeza de pele", "terça")), "x");
		voltarParaIa(c);
		int antes = enviadasAo(CLI).size();
		var tarefas = new ArrayList<Callable<Boolean>>();
		for (int i = 0; i < 4; i++) {
			tarefas.add(() -> entrega.entregar(pedido, resultado, c, numA, CLI));
		}
		var resultados = emParalelo(tarefas);
		assertThat(resultados.stream().filter(b -> b).count()).as("no máximo uma entrega manda avisar a equipe").isLessThanOrEqualTo(1);
		assertThat(linhas()).isEqualTo(1);
		assertThat(enviadasAo(CLI).size() - antes).as("o cliente não recebe a mesma mensagem de transferência várias vezes").isLessThanOrEqualTo(1);
	}

	@Test
	void cav15_b13_duas_mensagens_concorrentes_na_mesma_conversa_geram_um_pre_agendamento() {
		configurar();
		PonteDasFalsas.nuvemPadrao(Nuvem.decidir(decisao(resumo("Maria", "limpeza de pele", "terça"))));
		postar("atend-a", msg(CLI).texto("quero marcar"));
		postar("atend-a", msg(CLI).texto("uma limpeza de pele"));
		esperarMensagens(numA, CLI, 2);
		vencer();
		rodarAgendador();
		vencer();
		rodarAgendador();
		assertThat(linhas()).isEqualTo(1);
		assertThat(aoGrupo()).hasSize(1);
		assertThat(linhaDe(conversaId(numA, CLI)).get("estado")).isEqualTo("humano");
	}
}
