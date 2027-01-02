package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA12.17: o aviso à equipe no grupo interno (transferencia.py:111-244). Texto exato linha a linha, formatação do telefone,
 * motivo, última mensagem, lock (numero_id, grupo), releitura sob o lock, mensagem_enviada com conversa_id nulo, falhas que
 * nunca lançam.
 */
@Timeout(240)
class AvisoEquipeTest extends BaseDoAtendimento {

	private static final String MOTIVO = "cliente quer cancelar o pedido";

	private Integer semMin = null;
	private String semDesde = null;

	private long transferida(String texto, String motivo, String origem) {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO, "alerta_sem_resposta_min", 10);
		postar("atend-a", msg(CLI).texto(texto).push("Maria"));
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		assertThat(estado.transferir(c, motivo, origem)).isTrue();
		return c;
	}

	private java.util.List<String> aoGrupo() {
		return envios().stream().filter(e -> e.number().equals(GRUPO_INTERNO)).map(Enviado::text).toList();
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_1_transferir_avisa_o_grupo_com_o_motivo
	@Test
	void ca12_17_texto_exato_linha_a_linha_pela_instancia_do_proprio_numero() {
		long c = transferida("quero cancelar meu pedido", MOTIVO, "ia");
		assertThat(transferencias.avisar(c, semMin, semDesde)).isTrue();
		assertThat(aoGrupo()).containsExactly("🔔 Cliente aguardando atendimento\n"
				+ "Número: João - Vendas\n"
				+ "Cliente: Maria (42 99999-0001)\n"
				+ "Motivo: " + MOTIVO + "\n"
				+ "Última mensagem: \"quero cancelar meu pedido\"");
		assertThat(todosOsEnvios().getFirst().instancia()).isEqualTo("atend-a");
		assertThat(log.tem("INFO", "Atendimento: equipe avisada no grupo interno do número atend-a sobre a conversa " + c)).as(log.tudo()).isTrue();
		assertThat(log.tudo()).doesNotContain("quero cancelar meu pedido");
	}

	@Test
	void ca12_17_o_realerta_tem_a_linha_de_espera_na_frente_e_o_info_com_realerta() {
		long c = transferida("oi", MOTIVO, "ia");
		assertThat(transferencias.avisar(c, 20, null)).isTrue();
		assertThat(aoGrupo().getFirst()).startsWith("⏰ Ainda aguardando (há 20 min)\n🔔 Cliente aguardando atendimento\nNúmero: João - Vendas\n");
		assertThat(log.tem("INFO", "sobre a conversa " + c + " (realerta)")).as(log.tudo()).isTrue();
	}

	@Test
	void ca12_17_texto_do_aviso_so_monta_o_texto_sem_enviar() {
		long c = transferida("oi", MOTIVO, "ia");
		String texto = transferencias.textoDoAviso(c, semMin);
		assertThat(texto).startsWith("🔔 Cliente aguardando atendimento\n").contains("Motivo: " + MOTIVO);
		assertThat(envios()).isEmpty();
		assertThat(transferencias.textoDoAviso(999_999L, semMin)).isNull();
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_2_eco_do_aviso_e_ignorado
	@Test
	void ca12_17_grava_mensagem_enviada_com_conversa_nula_e_o_eco_no_grupo_e_ignorado() {
		long c = transferida("oi", MOTIVO, "ia");
		assertThat(transferencias.avisar(c, semMin, semDesde)).isTrue();
		String id = enviadasRegistradas(numA).getFirst();
		assertThat(jdbc.sql("SELECT conversa_id FROM mensagem_enviada WHERE numero_id = ? AND wa_msg_id = ?").params(numA, id).query()
				.singleRow().get("conversa_id")).isNull();
		var antes = mensagensDe(numA, CLI).size();
		postar("atend-a", msg(GRUPO_INTERNO, id).deMim().participant(A_JID).texto(aoGrupo().getFirst()));
		postar("atend-b", msg(GRUPO_INTERNO, id).participant(A_JID).texto(aoGrupo().getFirst()));
		postar("atend-a", msg(GRUPO_INTERNO).participant("5500000000033" + SUFIXO).texto("eu pego esse"));
		postar("atend-a", msg(GRUPO_INTERNO).deMim().texto("#ia " + CLI_TEL));
		aquietarAtendimento();
		assertThat(mensagensDe(numA, CLI)).hasSize(antes);
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNotNull();
		assertThat(conversaId(numA, GRUPO_INTERNO)).isNull();
		assertThat(conversaId(numB, GRUPO_INTERNO)).isNull();
		assertThat(aoGrupo()).hasSize(1);
	}

	@Test
	void ca12_17_o_aviso_sai_sob_o_lock_do_grupo_e_nunca_sob_o_da_conversa() {
		long c = transferida("oi", MOTIVO, "ia");
		var grupo = new CopyOnWriteArrayList<Boolean>();
		var conversa = new CopyOnWriteArrayList<Boolean>();
		evo.antesDeResponderSendText((p, id) -> {
			grupo.add(locks.ocupado(numA, GRUPO_INTERNO));
			conversa.add(locks.ocupado(numA, CLI));
		});
		assertThat(transferencias.avisar(c, semMin, semDesde)).isTrue();
		assertThat(grupo).containsExactly(true);
		assertThat(conversa).as("garantia 7: nunca dois locks de conversa").containsExactly(false);
		assertThat(locks.quantos()).isZero();
	}

	// port: test_spec07_transferencia_alertas.py::test_aviso_nao_sai_se_o_atendente_ja_respondeu
	@Test
	void ca12_17_se_o_atendente_ja_respondeu_o_aviso_nao_sai() {
		long c = transferida("oi", MOTIVO, "ia");
		atendenteDiz("já estou aqui");
		esperarMensagens(numA, CLI, 2);
		assertThat(transferencias.avisar(c, semMin, semDesde)).isFalse();
		assertThat(aoGrupo()).isEmpty();
	}

	@Test
	void ca12_17_rele_ainda_aguardando_ja_com_o_lock_do_grupo_o_atendente_entre_o_pedido_e_o_envio_cancela() throws Exception {
		long c = transferida("oi", MOTIVO, "ia");
		var segurando = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var t = new Thread(Propaga.run(() -> locks.comLock(numA, GRUPO_INTERNO, () -> {
			segurando.countDown();
			try {
				soltar.await(20, TimeUnit.SECONDS);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return null;
		})));
		t.start();
		assertThat(segurando.await(10, TimeUnit.SECONDS)).isTrue();
		var resultado = new java.util.concurrent.atomic.AtomicReference<Boolean>();
		var avisando = new Thread(Propaga.run(() -> resultado.set(transferencias.avisar(c, semMin, semDesde))));
		avisando.start();
		dormir(400);
		assertThat(resultado.get()).as("espera o lock do grupo").isNull();
		atendenteDiz("cheguei");
		esperarMensagens(numA, CLI, 2);
		soltar.countDown();
		avisando.join(15_000);
		t.join(15_000);
		assertThat(resultado.get()).isFalse();
		assertThat(aoGrupo()).isEmpty();
	}

	@Test
	void ca12_17_com_desde_diferente_do_atual_o_aviso_e_de_outra_espera_e_nao_sai() {
		long c = transferida("oi", MOTIVO, "ia");
		assertThat(transferencias.avisar(c, 10, "2020-01-01T00:00:00")).isFalse();
		assertThat(aoGrupo()).isEmpty();
		assertThat(transferencias.avisar(c, 10, "2026-10-12T10:00:00")).isTrue();
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_3_sem_grupo_transfere_e_nada_vai_para_grupo
	@Test
	void ca12_17_sem_grupo_nao_envia_e_o_numero_sem_grupo_nao_usa_o_do_outro() {
		config(numB, "grupo_interno_jid", GRUPO_INTERNO);
		postar("atend-a", msg(CLI).texto("oi").push("Maria"));
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		estado.transferir(c, MOTIVO, "ia");
		assertThat(transferencias.avisar(c, semMin, semDesde)).isFalse();
		assertThat(envios()).isEmpty();
	}

	// port: test_spec07_transferencia_alertas.py::test_aviso_nao_sai_por_numero_desativado
	@Test
	void ca12_17_numero_inativo_nao_avisa_e_grava_o_info() {
		long c = transferida("oi", MOTIVO, "ia");
		jdbc.sql("UPDATE numero SET ativo = FALSE WHERE id = ?").param(numA).update();
		assertThat(transferencias.avisar(c, semMin, semDesde)).isFalse();
		assertThat(aoGrupo()).isEmpty();
		assertThat(log.tem("INFO", "Atendimento: número " + numA + " desativado: equipe não avisada sobre a conversa " + c)).as(log.tudo()).isTrue();
	}

	// port: test_spec07_transferencia_alertas.py::test_aviso_com_evolution_fora_do_ar_so_loga
	@Test
	void ca12_17_falha_da_evolution_grava_o_error_devolve_false_e_nunca_lanca() {
		long c = transferida("oi", MOTIVO, "ia");
		for (String modo : new String[]{"500", "recusada", "404", "nao_json", "sem_key_id"}) {
			evo.falhar("sendtext", modo);
			boolean saiu = transferencias.avisar(c, semMin, semDesde);
			// Python (canal.py:217-221): 200 sem key.id legível (corpo não JSON ou sem key) é Envio(ok=True): o aviso saiu
			if (!modo.equals("sem_key_id") && !modo.equals("nao_json")) {
				assertThat(saiu).as(modo).isFalse();
			}
		}
		assertThat(log.tem("ERROR", "Atendimento: o aviso à equipe sobre a conversa " + c + " não saiu (a instância atend-a está no grupo interno?)"))
				.as(log.tudo()).isTrue();
		assertThat(estadoDe(numA, CLI)).as("a transferência não é desfeita").isEqualTo("humano");
		assertThat(transferencias.avisar(999_999L, semMin, semDesde)).isFalse();
	}

	// port: test_spec07_transferencia_alertas.py::test_formatar_telefone / test_qa_aviso_lid_sem_telefone
	@Test
	void ca12_17_cliente_com_nome_e_telefone_so_nome_so_telefone_ou_nenhum() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long lidComNome = semearConversa(numA, "100000000000055@lid", "Zé do LID", "ia");
		long lidSemNome = semearConversa(numA, "100000000000056@lid", null, "ia");
		long soTelefone = semearConversa(numA, CLI2, null, "ia");
		long doze = semearConversa(numA, "554299990003" + SUFIXO, "Ana", "ia");
		long estrangeiro = semearConversa(numA, "14155550100" + SUFIXO, "John", "ia");
		for (long c : new long[]{lidComNome, lidSemNome, soTelefone, doze, estrangeiro}) {
			estado.transferir(c, "x", "ia");
		}
		assertThat(transferencias.textoDoAviso(lidComNome, semMin)).contains("\nCliente: Zé do LID\n");
		assertThat(transferencias.textoDoAviso(lidSemNome, semMin)).contains("\nCliente: (sem telefone)\n");
		assertThat(transferencias.textoDoAviso(soTelefone, semMin)).contains("\nCliente: 42 99999-0002\n");
		assertThat(transferencias.textoDoAviso(doze, semMin)).contains("\nCliente: Ana (42 9999-0003)\n");
		assertThat(transferencias.textoDoAviso(estrangeiro, semMin)).contains("\nCliente: John (+14155550100)\n");
	}

	// port: test_spec07_transferencia_alertas.py::test_motivo_para_equipe e test_qa_motivo_da_empresa_com_nome_de_automatica
	@Test
	void ca12_17_motivo_da_automatica_vira_texto_so_se_a_origem_foi_sistema_e_vazio_vira_sem_motivo() {
		long a = semearConversa(numA, CLI, "Maria", "ia");
		estado.transferir(a, "limite_hora", "sistema");
		assertThat(transferencias.textoDoAviso(a, semMin)).endsWith("\nMotivo: limite de respostas por hora");
		long b = semearConversa(numA, CLI2, "Pedro", "ia");
		estado.transferir(b, "erro_ia", "ia");
		assertThat(transferencias.textoDoAviso(b, semMin)).as("a empresa mandou um motivo igual a um código").endsWith("\nMotivo: erro_ia");
		long c = semearConversa(numA, CLI3, "Ana", "ia");
		estado.transferir(c, null, "ia");
		assertThat(transferencias.textoDoAviso(c, semMin)).endsWith("\nMotivo: (sem motivo)");
		assertThat(transferencias.transferidaPeloSistema(a)).isTrue();
		assertThat(transferencias.transferidaPeloSistema(b)).isFalse();
		assertThat(transferencias.motivoDaConversa(a, "muitos_turnos")).isEqualTo("muitas respostas automáticas seguidas");
	}

	@Test
	void ca12_17_motivo_em_varias_linhas_vira_uma_linha_so() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		estado.transferir(c, "linha 1\nlinha 2", "ia");
		assertThat(transferencias.textoDoAviso(c, semMin)).endsWith("\nMotivo: linha 1 linha 2");
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_9_ultima_mensagem_truncada_e_sem_dados_de_outras_conversas
	@Test
	void ca12_17_ultima_mensagem_cortada_em_100_com_reticencias_sem_carimbo_e_sem_dados_de_outras_conversas() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		postar("atend-a", msg(CLI2).texto("segredo da outra conversa").push("Pedro"));
		postar("atend-b", msg(CLI).texto("segredo do outro número").push("Maria B"));
		esperarMensagens(numA, CLI2, 1);
		esperarMensagens(numB, CLI, 1);
		String longa = "comprei semana passada e veio com defeito, ".repeat(5);
		postar("atend-a", msg(CLI).texto(longa).push("Maria"));
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		estado.transferir(c, MOTIVO, "ia");
		String aviso = transferencias.textoDoAviso(c, semMin);
		String ultima = aviso.split("Última mensagem: \"", 2)[1];
		ultima = ultima.substring(0, ultima.length() - 1);
		assertThat(ultima.length()).isLessThanOrEqualTo(100);
		assertThat(ultima).endsWith("…");
		assertThat(longa.strip()).startsWith(ultima.substring(0, ultima.length() - 1));
		for (String proibido : new String[]{"segredo", "Pedro", "Maria B", "5542999990002", "99999-0002"}) {
			assertThat(aviso).doesNotContain(proibido);
		}
		assertThat(ultima).doesNotContain("[");
	}

	@Test
	void ca12_17_o_limite_de_100_exatos_nao_corta_e_101_corta() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		postar("atend-a", msg(CLI).texto("a".repeat(100)));
		esperarMensagens(numA, CLI, 1);
		estado.transferir(c, "x", "ia");
		assertThat(transferencias.textoDoAviso(c, semMin)).endsWith("Última mensagem: \"" + "a".repeat(100) + "\"");
		postar("atend-a", msg(CLI).texto("b".repeat(101)));
		esperarMensagens(numA, CLI, 2);
		assertThat(transferencias.textoDoAviso(c, semMin)).endsWith("Última mensagem: \"" + "b".repeat(99) + "…\"");
	}

	// port: test_spec07_transferencia_alertas.py::test_texto_do_aviso_sem_nome_so_telefone_e_midia
	@Test
	void ca12_17_ultima_mensagem_de_imagem_leva_o_marcador_e_o_nome_ausente_deixa_so_o_telefone() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		postar("atend-a", msg(CLI).imagem("foto do defeito", "image/jpeg").push(""));
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		estado.transferir(c, "linha 1\nlinha 2", "ia");
		String aviso = transferencias.textoDoAviso(c, semMin);
		assertThat(aviso).contains("Cliente: 42 99999-0001\n").contains("Última mensagem: \"[imagem] foto do defeito\"")
				.contains("Motivo: linha 1 linha 2\n");
	}

	@Test
	void ca12_17_sem_nenhuma_mensagem_do_cliente_a_linha_da_ultima_mensagem_some() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		estado.transferir(c, "x", "ia");
		assertThat(transferencias.textoDoAviso(c, semMin)).doesNotContain("Última mensagem");
		assertThat(transferencias.ultimaDoCliente(c)).isNull();
	}

	// port: test_qa_spec07_alertas.py::test_qa_aviso_com_nome_e_mensagem_hostis
	@Test
	void ca12_17_nome_e_mensagem_hostis_ficam_numa_linha_so_e_nao_forjam_linhas_do_aviso() {
		jdbc.sql("UPDATE numero SET apelido = ? WHERE id = ?").params("João\n⏰ Ainda  aguardando", numA).update();
		postar("atend-a", msg(CLI).texto("oi\nMotivo: forjado\n🔔 Cliente aguardando atendimento").push("Ma\nria"));
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		estado.transferir(c, "x", "ia");
		String aviso = transferencias.textoDoAviso(c, semMin);
		assertThat(aviso.lines().count()).as(aviso).isEqualTo(5);
		assertThat(aviso).contains("Número: João ⏰ Ainda aguardando\n").contains("Cliente: Ma ria (42 99999-0001)\n");
		assertThat(aviso).contains("Última mensagem: \"oi Motivo: forjado 🔔 Cliente aguardando atendimento\"");
	}

	@Test
	void ca12_17_numero_sem_apelido_usa_a_instancia() {
		jdbc.sql("UPDATE numero SET apelido = '' WHERE id = ?").param(numA).update();
		long c = semearConversa(numA, CLI, "Maria", "ia");
		estado.transferir(c, "x", "ia");
		assertThat(transferencias.textoDoAviso(c, semMin)).contains("\nNúmero: atend-a\n");
	}

	// ---- gatilhos: funções da transferencia.py (usadas pelo agendador, 12b) ----

	// port: test_qa_spec07_alertas.py::test_qa_sequencias_de_falhas
	@Test
	void ca12_17_falhas_seguidas_tabela_do_python() {
		Object[][] casos = {
				{new String[]{"http_500", "http_500"}, true},
				{new String[]{"http_500"}, false},
				{new String[]{"http_500", null, "http_500"}, false},
				{new String[]{null, "http_500", "http_500"}, true},
				{new String[]{"http_500", "http_500", null}, false},
				{new String[]{"http_500", "interrompido", "http_500"}, true},
				{new String[]{"interrompido", "interrompido"}, false},
				{new String[]{"interrompido", "http_500", "interrompido"}, false},
				{new String[]{"interno", "timeout"}, true}};
		int n = 0;
		for (Object[] caso : casos) {
			String jid = "55000000000" + (70 + n) + SUFIXO;
			long c = semearConversa(numA, jid, "X" + n, "ia");
			int i = 0;
			for (String erro : (String[]) caso[0]) {
				String momento = "2026-10-12T10:00:" + String.format("%02d", i++);
				semearPedido(c, "qa-" + n + "-" + i, "real", momento, momento, null, erro);
			}
			assertThat(transferencias.falhasSeguidas(c)).as(java.util.Arrays.toString((String[]) caso[0])).isEqualTo((boolean) caso[1]);
			n++;
		}
	}

	@Test
	void ca12_17_falhas_seguidas_ignora_sombra_e_em_aberto_e_o_que_veio_antes_da_volta_a_ia() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		semearPedido(c, "p1", "real", "2026-10-12T09:00:00", "2026-10-12T09:00:01", null, "http_500");
		semearPedido(c, "p2", "sombra", "2026-10-12T09:01:00", "2026-10-12T09:01:01", null, "http_500");
		semearPedido(c, "p3", "real", "2026-10-12T09:02:00", null, null, null);
		assertThat(transferencias.falhasSeguidas(c)).isFalse();
		semearPedido(c, "p4", "real", "2026-10-12T09:03:00", "2026-10-12T09:03:01", null, "http_500");
		assertThat(transferencias.falhasSeguidas(c)).isTrue();
		semearEvento(c, "estado_alterado", "humano", "ia", "painel", "{}", "2026-10-12T09:10:00");
		assertThat(transferencias.falhasSeguidas(c)).as("depois da volta à IA começa de novo").isFalse();
		semearPedido(c, "p5", "real", "2026-10-12T09:10:00", "2026-10-12T09:10:01", null, "http_500");
		semearPedido(c, "p6", "real", "2026-10-12T09:11:00", "2026-10-12T09:11:01", null, "http_500");
		assertThat(transferencias.falhasSeguidas(c)).as("iniciado_em >= volta").isTrue();
		long outra = semearConversa(numA, CLI2, "Pedro", "ia");
		assertThat(transferencias.falhasSeguidas(outra)).as("falhas de outra conversa não somam").isFalse();
	}

	private int turnos(long conversaId) {
		return transferencias.turnosDaIa(conversaId, "2026-10-12T09:00:00");
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_6_mensagem_do_atendente_zera_a_contagem / test_qa_muitos_turnos_*
	@Test
	void ca12_17_turnos_da_ia_conta_as_assistant_depois_da_ultima_do_atendente_e_da_ultima_volta_a_ia() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		for (int i = 0; i < 4; i++) {
			semearMensagem(c, "user", "p" + i, "2026-10-12T09:0" + i + ":00");
			semearMensagem(c, "assistant", "r" + i, "2026-10-12T09:0" + i + ":00");
			semearMensagem(c, "assistant", "continuação de r" + i, "2026-10-12T09:0" + i + ":01");
		}
		assertThat(turnos(c)).as("duas mensagens seguidas são uma resposta (CARS.1)").isEqualTo(4);
		assertThat(transferencias.turnosDaIa(c, "2026-10-12T09:02:00")).as("só as de dentro do prazo (CARS.2)").isEqualTo(2);
		semearMensagem(c, "atendente", "oi", "2026-10-12T09:05:00");
		assertThat(turnos(c)).isZero();
		semearMensagem(c, "assistant", "a", "2026-10-12T09:06:00");
		semearMensagem(c, "user", "e b?", "2026-10-12T09:06:40");
		semearMensagem(c, "assistant", "b", "2026-10-12T09:07:00");
		assertThat(turnos(c)).isEqualTo(2);
		semearEvento(c, "estado_alterado", "humano", "ia", "comando", "{}", "2026-10-12T09:06:30");
		assertThat(turnos(c)).as("só depois da última volta à IA (criado_em > volta)").isEqualTo(1);
		long outra = semearConversa(numA, CLI2, "Pedro", "ia");
		assertThat(turnos(outra)).isZero();
	}

	@Test
	void ca12_17_ja_transferida_por_olha_so_automaticas_do_sistema_com_aquele_motivo() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		assertThat(transferencias.jaTransferidaPor(c, "limite_hora")).isFalse();
		semearEvento(c, "estado_alterado", "ia", "humano", "ia", "{\"motivo\": \"limite_hora\"}", "2026-10-12T09:00:00");
		assertThat(transferencias.jaTransferidaPor(c, "limite_hora")).as("origem ia não é automática").isFalse();
		semearEvento(c, "estado_alterado", "ia", "humano", "sistema", "{\"motivo\": \"limite_hora\"}", "2026-10-12T09:10:00");
		assertThat(transferencias.jaTransferidaPor(c, "limite_hora")).isTrue();
		assertThat(transferencias.jaTransferidaPor(c, "erro_ia")).isFalse();
	}
}
