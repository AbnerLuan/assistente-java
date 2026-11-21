package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA12.8: os comandos #ia e #silenciar no chat consigo mesmo (comandos.py), pelo webhook, com a EvolutionFalsa. Respostas de
 * texto exato, formatos de telefone, nono dígito, origem do comando, envio sob o lock do próprio chat com mensagem_enviada
 * gravada antes de soltar.
 */
@Timeout(240)
class ComandosNoChatTest extends BaseDoAtendimento {

	private static final String AJUDA = "Comandos: #ia <telefone>, #silenciar <telefone>";
	private static final String BLOQUEADO = "Contato bloqueado no painel: desbloqueie antes";

	private long humano(String jid, String nome) {
		return semearConversa(numA, jid, nome, "humano");
	}

	private String estadoDaConversa(long c) {
		return (String) linhaDe(c).get("estado");
	}

	private void semResposta(String texto) {
		int antes = envios().size();
		postar("atend-a", msg(A_JID).deMim().texto(texto));
		aquietarAtendimento();
		assertThat(envios().size()).as("sem resposta a: " + texto).isEqualTo(antes);
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_7_ia_no_chat_consigo_mesmo
	@Test
	void ca12_8_ia_reativa_responde_com_o_apelido_e_grava_o_evento_de_origem_comando() {
		long c = humano(CLI, "Maria");
		assertThat(comando("#ia " + CLI_TEL)).isEqualTo("✅ IA reativada para Maria");
		assertThat(estadoDaConversa(c)).isEqualTo("ia");
		var ev = eventos(c).getLast();
		assertThat(ev.get("tipo")).isEqualTo("estado_alterado");
		assertThat(ev.get("de")).isEqualTo("humano");
		assertThat(ev.get("para")).isEqualTo("ia");
		assertThat(ev.get("origem")).isEqualTo("comando");
		assertThat(ev.get("dados_json")).isEqualTo("{}");
		var e = todosOsEnvios().getFirst();
		assertThat(e.instancia()).isEqualTo("atend-a");
		assertThat(e.number()).as("a resposta sai no próprio chat, nunca para o cliente").isEqualTo(A_JID);
		assertThat(log.tem("INFO", "Atendimento: comando #ia do atendente na conversa " + c + " (número atend-a)")).as(log.tudo()).isTrue();
	}

	// port: test_spec06_ia_respondendo.py::test_silenciar
	@Test
	void ca12_8_silenciar_responde_e_silencia() {
		long c = humano(CLI, "Maria");
		assertThat(comando("#silenciar " + CLI_TEL)).isEqualTo("🔇 IA silenciada para Maria");
		assertThat(estadoDaConversa(c)).isEqualTo("silenciada");
		assertThat(eventos(c).getLast().get("origem")).isEqualTo("comando");
	}

	@Test
	void ca12_8_sem_apelido_o_nome_e_o_telefone_do_jid() {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) "
				+ "VALUES (?, ?, NULL, 'individual', 'MODULO', 'atendimento', 1, '2026-10-01T00:00:00')").params(numA, CLI).update();
		assertThat(comando("#ia " + CLI_TEL)).isEqualTo("✅ IA reativada para " + CLI_TEL);
		assertThat(estadoDe(numA, CLI)).as("garantir_linha cria a linha de estado se faltar").isEqualTo("ia");
	}

	// port: test_qa_spec06_comandos.py::test_qa_formatos_de_telefone_validos
	@ParameterizedTest
	@ValueSource(strings = { "#ia\t+55 (42) 9 9999-0001", "#ia 55 42 9 9999 0001", "#ia   5542999990001   ", "#ia\n5542999990001",
			"#Ia 55-42-99999-0001", "#ia\u00a05542999990001", "#ia (42)99999-0001", "  #ia 5542999990001", "#IA 5542999990001",
			"#ia 42 99999 0001" })
	void ca12_8_formatos_de_telefone_validos(String texto) {
		long c = humano(CLI, "Maria");
		assertThat(comando(texto)).isEqualTo("✅ IA reativada para Maria");
		assertThat(estadoDaConversa(c)).isEqualTo("ia");
	}

	// port: test_qa_spec06_comandos.py::test_qa_comando_por_extended_text_message
	@Test
	void ca12_8_comando_por_extended_text_message() {
		long c = humano(CLI, "Maria");
		int antes = envios().size();
		postar("atend-a", msg(A_JID).deMim().estendida("#silenciar " + CLI_TEL));
		esperarEnvios(antes + 1);
		assertThat(estadoDaConversa(c)).isEqualTo("silenciada");
	}

	// port: test_qa_spec06_comandos.py::test_qa_telefone_estrangeiro_com_mais_nao_ganha_55
	@Test
	void ca12_8_telefone_estrangeiro_com_mais_nao_ganha_55() {
		long c = semearConversa(numA, "14155550100" + SUFIXO, "John", "humano");
		assertThat(comando("#ia +1 415 555 0100")).isEqualTo("✅ IA reativada para John");
		assertThat(estadoDaConversa(c)).isEqualTo("ia");
	}

	// port: test_qa_spec06_comandos.py::test_qa_silenciar_com_nono_digito
	@Test
	void ca12_8_telefone_com_nono_digito_acha_a_conversa_sem_o_nono() {
		long c = semearConversa(numA, "554299540171" + SUFIXO, "Joana", "humano");
		assertThat(comando("#silenciar +55 (42) 99954-0171")).isEqualTo("🔇 IA silenciada para Joana");
		assertThat(estadoDaConversa(c)).isEqualTo("silenciada");
	}

	// port: test_qa_spec06_comandos.py::test_qa_nono_digito_com_as_duas_formas_vale_a_exata
	@Test
	void ca12_8_com_as_duas_formas_vale_a_exata() {
		long com9 = semearConversa(numA, "5542999540171" + SUFIXO, "Com nove", "humano");
		long sem9 = semearConversa(numA, "554299540171" + SUFIXO, "Sem nove", "humano");
		comando("#ia 5542999540171");
		assertThat(estadoDaConversa(com9)).isEqualTo("ia");
		assertThat(estadoDaConversa(sem9)).isEqualTo("humano");
		comando("#silenciar 554299540171");
		assertThat(estadoDaConversa(sem9)).isEqualTo("silenciada");
		assertThat(estadoDaConversa(com9)).isEqualTo("ia");
	}

	// port: test_qa_spec06_comandos.py::test_qa_texto_hostil_mostra_ajuda_e_nao_muda_nada
	@ParameterizedTest
	@ValueSource(strings = { "#ia 99999999999999999999999", "#ia 🙂", "#ia ٥٥٤٢٩٩٩٩٩٠٠٠١", "#ia 5542999990001\u0000", "#ia 5542999990001 e mais texto",
			"#ia 5542999990001@s.whatsapp.net", "#ia ++--()", "#ia\u202e1000999992455", "#xyz", "#", "#ia", "#ia 123", "#silenciar", "#iá 5542999990001",
			"#ia_ 5542999990001", "#ia5542999990001" })
	void ca12_8_comando_desconhecido_ou_telefone_invalido_mostra_a_ajuda_e_nao_muda_nada(String texto) {
		long c = humano(CLI, "Maria");
		assertThat(comando(texto)).isEqualTo(AJUDA);
		assertThat(estadoDaConversa(c)).isEqualTo("humano");
		assertThat(eventos(c)).isEmpty();
		assertThat(envios()).hasSize(1);
	}

	@Test
	void ca12_8_hashes_em_excesso_e_telefone_de_5000_digitos_mostram_a_ajuda() {
		humano(CLI, "Maria");
		assertThat(comando("#".repeat(3000))).isEqualTo(AJUDA);
		assertThat(comando("#ia " + "9".repeat(5000))).isEqualTo(AJUDA);
	}

	// port: test_spec06_ia_respondendo.py::test_comando_desconhecido_ou_sem_telefone_mostra_a_ajuda
	@Test
	void ca12_8_texto_sem_hash_nao_tem_resposta() {
		long c = humano(CLI, "Maria");
		semResposta("nota pra mim");
		semResposta("ia " + CLI_TEL);
		semResposta("✅ IA reativada para Maria");
		semResposta(AJUDA);
		semResposta("Não achei conversa com 5542988887777 neste número");
		semResposta(BLOQUEADO);
		semResposta("   ");
		assertThat(estadoDaConversa(c)).isEqualTo("humano");
	}

	// port: test_qa_spec06_comandos.py::test_qa_telefone_do_proprio_numero_ou_de_grupo_nao_acha
	@Test
	void ca12_8_conversa_que_nao_existe_responde_nao_achei_com_o_telefone_normalizado() {
		long c = humano(CLI, "Maria");
		assertThat(comando("#ia (42) 98888-7777")).isEqualTo("Não achei conversa com 5542988887777 neste número");
		assertThat(comando("#ia " + A_TEL)).isEqualTo("Não achei conversa com " + A_TEL + " neste número");
		assertThat(comando("#ia 120363000000000000")).isEqualTo("Não achei conversa com 120363000000000000 neste número");
		assertThat(estadoDaConversa(c)).isEqualTo("humano");
		assertThat(conversaId(numA, A_JID)).isNull();
	}

	@Test
	void ca12_8_conversa_de_outro_destino_nao_conta_como_conversa_do_atendimento() {
		conversa(numA, CLI, "individual", 1, "AGENTE", agenteAtivo(), 0, null);
		assertThat(comando("#ia " + CLI_TEL)).isEqualTo("Não achei conversa com " + CLI_TEL + " neste número");
	}

	// port: test_spec06_ia_respondendo.py::test_contato_bloqueado_nao_volta_pelo_comando
	@Test
	void ca12_8_contato_bloqueado_responde_o_texto_do_python_e_nada_muda() {
		long c = humano(CLI, "Maria");
		bloqueios.bloquear(numA, CLI, null);
		assertThat(estadoDaConversa(c)).isEqualTo("silenciada");
		assertThat(comando("#ia " + CLI_TEL)).isEqualTo(BLOQUEADO);
		assertThat(estadoDaConversa(c)).isEqualTo("silenciada");
		// silenciar o bloqueado vale (já está silenciada: sem mudança)
		assertThat(comando("#silenciar " + CLI_TEL)).isEqualTo("🔇 IA silenciada para Maria");
	}

	// port: test_qa_spec06_comandos.py::test_qa_comando_com_contato_bloqueado_por_variante_do_nono_digito
	@Test
	void ca12_8_bloqueio_gravado_sem_o_nono_digito_vale_para_o_comando_com_o_nono() {
		String jid = "554299540171" + SUFIXO;
		long c = semearConversa(numA, jid, "Joana", "humano");
		bloqueios.bloquear(numA, jid, null);
		assertThat(comando("#ia (42) 99954-0171")).isEqualTo(BLOQUEADO);
		assertThat(estadoDaConversa(c)).isEqualTo("silenciada");
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_7_ia_vindo_de_outro_chat_e_ignorado
	@Test
	void ca12_8_comando_vindo_de_outro_chat_nunca_executa_vira_mensagem_do_atendente() {
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		atendenteDiz("#silenciar " + CLI_TEL);
		esperarMensagens(numA, CLI, 2);
		assertThat(estadoDaConversa(c)).as("virou mensagem do atendente: humano").isEqualTo("humano");
		assertThat(envios()).isEmpty();
	}

	// port: test_qa_spec06_comandos.py::test_qa_atendente_escreve_comando_para_outro_numero_do_bot
	@Test
	void ca12_8_comando_escrito_para_o_telefone_de_outro_numero_do_bot_nao_e_comando() {
		long c = humano(CLI, "Maria");
		postar("atend-a", msg(B_JID).deMim().texto("#silenciar " + CLI_TEL));
		aquietarAtendimento();
		assertThat(estadoDaConversa(c)).isEqualTo("humano");
		assertThat(envios()).isEmpty();
	}

	// port: test_qa_spec06_comandos.py::test_qa_mensagem_nao_fromme_no_chat_do_proprio_numero_nao_e_comando
	@Test
	void ca12_8_mensagem_que_nao_e_fromme_no_chat_do_proprio_numero_nao_e_comando_nem_conversa() {
		long c = humano(CLI, "Maria");
		postar("atend-a", msg(A_JID).texto("#ia " + CLI_TEL).push("Impostor"));
		aquietarAtendimento();
		assertThat(estadoDaConversa(c)).isEqualTo("humano");
		assertThat(envios()).isEmpty();
		assertThat(conversaId(numA, A_JID)).isNull();
	}

	// port: test_qa_spec06_comandos.py::test_qa_comando_em_grupo_com_participant_lid
	@Test
	void ca12_8_comando_em_grupo_nunca_executa() {
		long c = humano(CLI, "Maria");
		postar("atend-a", msg(GRUPO_INTERNO).deMim().participant("99887766554433@lid").texto("#silenciar " + CLI_TEL));
		aquietarAtendimento();
		assertThat(estadoDaConversa(c)).isEqualTo("humano");
		assertThat(envios()).isEmpty();
	}

	// port: test_qa_spec06_comandos.py::test_qa_chat_consigo_mesmo_em_lid_sem_remote_jid_alt_e_ignorado
	@Test
	void ca12_8_chat_consigo_mesmo_pelo_lid_sem_alt_nunca_executa_e_nunca_vira_conversa() {
		jdbc.sql("UPDATE numero SET bot_lid = '99887766554433@lid' WHERE id = ?").param(numA).update();
		long c = humano(CLI, "Maria");
		postar("atend-a", msg("99887766554433@lid").deMim().texto("#silenciar " + CLI_TEL));
		aquietarAtendimento();
		assertThat(estadoDaConversa(c)).isEqualTo("humano");
		assertThat(envios()).isEmpty();
		assertThat(conversaId(numA, "99887766554433@lid")).isNull();
		assertThat(contar("atendimento_conversa", "conversa_id <> ?", c)).isZero();
	}

	// port: test_spec06_ia_respondendo.py::test_comando_com_lid_vale_pelo_remote_jid_alt
	@Test
	void ca12_8_comando_pelo_lid_com_remote_jid_alt_do_telefone_executa() {
		long c = humano(CLI, "Maria");
		int antes = envios().size();
		postar("atend-a", msg("99887766554433@lid").deMim().remoteJidAlt(A_JID).texto("#ia " + CLI_TEL));
		esperarEnvios(antes + 1);
		assertThat(estadoDaConversa(c)).isEqualTo("ia");
	}

	// port: test_spec04_atendimento.py::test_chat_consigo_mesmo_ignorado
	@Test
	void ca12_8_o_chat_consigo_mesmo_nunca_vira_conversa_nem_com_nota_nem_com_eco_do_cliente() {
		postar("atend-a", msg(A_JID).deMim().texto("nota sem comando"));
		postar("atend-a", msg(A_JID).texto("eco do proprio"));
		postar("atend-a", msg("777777@lid").deMim().remoteJidAlt(A_JID).texto("via lid"));
		aquietarAtendimento();
		assertThat(conversaId(numA, A_JID)).isNull();
		assertThat(contar("atendimento_conversa", "")).isZero();
		assertThat(envios()).isEmpty();
	}

	// port: test_spec06_ia_respondendo.py::test_comando_repetido_pelo_mesmo_id_responde_uma_vez
	@Test
	void ca12_8_comando_repetido_pelo_mesmo_key_id_responde_uma_vez() {
		humano(CLI, "Maria");
		postar("atend-a", msg(A_JID, "CMD-1").deMim().texto("#ia " + CLI_TEL));
		esperarEnvios(1);
		postar("atend-a", msg(A_JID, "CMD-1").deMim().texto("#ia " + CLI_TEL));
		aquietarAtendimento();
		assertThat(envios()).hasSize(1);
	}

	// port: test_v1_silenciar_encerra_a_transferencia_pendente (spec 07) e test_post_estado_ia_limpa_aguardando
	@Test
	void ca12_8_silenciar_encerra_a_transferencia_pendente_e_ia_limpa_o_aguardando() {
		long c = humano(CLI, "Maria");
		aguardando(c, "2026-10-12T09:30:00", "cancelamento", 2);
		comando("#silenciar " + CLI_TEL);
		var linha = linhaDe(c);
		assertThat(linha.get("estado")).isEqualTo("silenciada");
		assertThat(linha.get("aguardando_humano_desde")).isNull();
		assertThat(linha.get("motivo_transferencia")).isNull();
		assertThat(num(linha.get("alertas_enviados"))).isZero();
		long c2 = semearConversa(numA, CLI2, "Pedro", "humano");
		aguardando(c2, "2026-10-12T09:30:00", "x", 1);
		comando("#ia 5542999990002");
		assertThat(linhaDe(c2).get("aguardando_humano_desde")).isNull();
		assertThat(linhaDe(c2).get("estado")).isEqualTo("ia");
	}

	// ---- envio sob o lock do próprio chat, mensagem_enviada antes de soltar (garantia 9) ----

	@Test
	void ca12_8_a_resposta_sai_sob_o_lock_do_proprio_chat_e_o_registro_existe_antes_de_soltar() {
		humano(CLI, "Maria");
		var vistos = new CopyOnWriteArrayList<Boolean>();
		var conversaOcupada = new CopyOnWriteArrayList<Boolean>();
		evo.antesDeResponderSendText((p, id) -> {
			vistos.add(locks.ocupado(numA, A_JID));
			conversaOcupada.add(locks.ocupado(numA, CLI));
		});
		String resposta = comando("#ia " + CLI_TEL);
		assertThat(resposta).isEqualTo("✅ IA reativada para Maria");
		assertThat(vistos).containsExactly(true);
		assertThat(conversaOcupada).as("o lock da conversa do cliente não é o do chat consigo mesmo").containsExactly(false);
		esperarAte(() -> locks.quantos() == 0, 10);
		assertThat(enviadasRegistradas(numA)).hasSize(1);
		String id = enviadasRegistradas(numA).getFirst();
		// o eco da resposta é ignorado (sem conversa, sem comando, sem resposta nova)
		postar("atend-a", msg(A_JID, id).deMim().texto(resposta));
		aquietarAtendimento();
		assertThat(envios()).hasSize(1);
		assertThat(log.tem("DEBUG", "Eco do envio " + id + " ignorado")).as(log.tudo()).isTrue();
	}

	// port: test_qa_spec06_comandos.py::test_qa_resposta_ao_comando_com_evolution_falhando
	@Test
	void ca12_8_a_falha_do_envio_so_grava_o_log_e_o_estado_ja_mudou_e_o_webhook_responde_200() {
		long c = humano(CLI, "Maria");
		evo.falhar("sendtext", "500");
		postar("atend-a", msg(A_JID).deMim().texto("#ia " + CLI_TEL));
		aquietarAtendimento();
		assertThat(estadoDaConversa(c)).isEqualTo("ia");
		assertThat(log.tem("ERROR", "Atendimento: a resposta ao comando no chat do número atend-a não foi enviada")).as(log.tudo()).isTrue();
		assertThat(enviadasRegistradas(numA)).isEmpty();
		assertThat(envios().stream().filter(e -> !e.number().equals(A_JID))).isEmpty();
	}

	// port: test_qa_spec06_comandos.py::test_qa_resposta_ao_comando_com_canal_levantando (Evolution recusando a conexão)
	@Test
	void ca12_8_evolution_que_derruba_a_conexao_nao_impede_a_mudanca_de_estado() {
		long c = humano(CLI, "Maria");
		evo.falhar("sendtext", "recusada");
		postar("atend-a", msg(A_JID).deMim().texto("#silenciar " + CLI_TEL));
		aquietarAtendimento();
		assertThat(estadoDaConversa(c)).isEqualTo("silenciada");
	}

	// port: test_qa_spec06_comandos.py::test_qa_ia_e_silenciar_simultaneos
	@Test
	void ca12_8_ia_e_silenciar_simultaneos_terminam_coerentes_com_as_duas_respostas() {
		long c = humano(CLI, "Maria");
		List<Callable<Object>> tarefas = new ArrayList<>();
		tarefas.add(() -> postar("atend-a", msg(A_JID).deMim().texto("#ia " + CLI_TEL)));
		tarefas.add(() -> postar("atend-a", msg(A_JID).deMim().texto("#silenciar " + CLI_TEL)));
		emParalelo(tarefas);
		esperarEnvios(2);
		aquietarAtendimento();
		assertThat(envios().stream().map(Enviado::text).sorted().toList())
			.isEqualTo(List.of("✅ IA reativada para Maria", "🔇 IA silenciada para Maria").stream().sorted().toList());
		String ultimo = (String) eventos(c).getLast().get("para");
		assertThat(ultimo).isEqualTo(estadoDaConversa(c));
	}
}
