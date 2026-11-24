package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CA08.22 (D13): LIMPAR, ANOTAR, MEMORIA/MEMÓRIA e ESQUECER, com as respostas exatas de agentes.py:762-791, entrando pelo
 * webhook. Comandos não gravam mensagem e nunca chamam o cérebro; "comando" usa o strip/split/upper do Python.
 * Fonte: test_agente.py, test_volta1.py (esquecer), test_volta2.py (limite de dígitos), test_volta5.py.
 */
@Timeout(120)
class ComandosNoWebhookTest extends BaseDoTratador {

	private long c;

	private void prepara() {
		c = autorizada(CLIENTE);
	}

	private void semCerebroNemMensagem() {
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(contar("mensagem", "conversa_id = ?", c)).isZero();
	}

	// port: test_limpar_sem_mensagens
	@Test
	void ca08_22_limpar_responde_e_zera_contexto_janela_e_resumo_sem_apagar_mensagens() {
		prepara();
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, ?, 'user', 'a', '2026-10-01T00:00:00')")
				.params(c, CLIENTE).update();
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, ?, 'assistant', 'b', '2026-10-01T00:00:01')")
				.params(c, CLIENTE).update();
		long ultima = jdbc.sql("SELECT max(id) FROM mensagem").query(Long.class).single();
		jdbc.sql("UPDATE conversa SET janela_desde_id = 1, resumo = 'r', resumo_atualizado_em = '2026-10-01T00:00:00', resumo_versao = 3 WHERE id = ?")
				.param(c).update();
		assertThat(comando("LIMPAR")).isEqualTo("Histórico limpo. Começando do zero.");
		var l = conversaDe(c);
		assertThat(((Number) l.get("contexto_desde_id")).longValue()).isEqualTo(ultima);
		assertThat(l.get("janela_desde_id")).isEqualTo(0);
		assertThat(l.get("resumo")).isNull();
		assertThat(l.get("resumo_atualizado_em")).isNull();
		assertThat(l.get("resumo_versao")).isEqualTo(4);
		assertThat(contar("mensagem", "conversa_id = ?", c)).isEqualTo(2);
		assertThat(cerebro.chamadas()).isEmpty();
	}

	@Test
	void ca08_22_limpar_sem_mensagens_responde_igual() {
		prepara();
		assertThat(comando("LIMPAR")).isEqualTo("Histórico limpo. Começando do zero.");
		assertThat(conversaDe(c).get("contexto_desde_id")).isEqualTo(0);
	}

	// port: test_comandos_fluxo_completo_e_pontuacao_de_audio
	@ParameterizedTest
	@ValueSource(strings = {"limpar", "Limpar.", "LIMPAR!", "  limpar  ", "limpar?", ".limpar,", " LIMPAR "})
	void ca08_22_limpar_com_pontuacao_de_audio_tambem_e_comando(String texto) {
		prepara();
		assertThat(comando(texto)).isEqualTo("Histórico limpo. Começando do zero.");
		semCerebroNemMensagem();
	}

	// port: test_limpar_com_argumento_vai_para_claude
	@ParameterizedTest
	@ValueSource(strings = {"LIMPAR tudo", "limpar a casa amanhã", "LIMPAR.  x", "LIMPAR\nisso"})
	void ca08_22_limpar_com_argumento_nao_e_comando_e_vai_ao_cerebro(String texto) {
		prepara();
		postar(msg(CLIENTE).texto(texto));
		esperarCerebro(1);
		assertThat(envios()).isEmpty();
	}

	// port: test_limpar_de_um_jid_nao_afeta_outro
	@Test
	void ca08_22_limpar_de_um_jid_nao_afeta_outro() {
		prepara();
		long outro = autorizada(TERCEIRO);
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, ?, 'user', 'x', '2026-10-01T00:00:00')")
				.params(c, CLIENTE).update();
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, ?, 'user', 'y', '2026-10-01T00:00:00')")
				.params(outro, TERCEIRO).update();
		comando("LIMPAR");
		assertThat(((Number) conversaDe(c).get("contexto_desde_id")).longValue()).isPositive();
		assertThat(conversaDe(outro).get("contexto_desde_id")).isEqualTo(0);
	}

	// port: test_anotar_sem_argumento e test_anotar_so_espacos
	@ParameterizedTest
	@ValueSource(strings = {"ANOTAR", "ANOTAR     ", "anotar.", "ANOTAR \t ", "ANOTAR "})
	void ca08_22_anotar_sem_argumento_responde_o_uso(String texto) {
		prepara();
		assertThat(comando(texto)).isEqualTo("Uso: ANOTAR <o que devo guardar>");
		assertThat(fatos(c)).isEmpty();
		semCerebroNemMensagem();
	}

	@Test
	void ca08_22_anotar_grava_o_fato_manual_e_responde_a_contagem() {
		prepara();
		assertThat(comando("ANOTAR gosta de café")).isEqualTo("Anotado como fato 1.");
		assertThat(comando("anotar: prefiro chá 🍵")).isEqualTo("Anotado como fato 2.");
		assertThat(fatos(c)).containsExactly("gosta de café", "prefiro chá 🍵");
		assertThat(jdbc.sql("SELECT DISTINCT origem FROM fato WHERE conversa_id = ?").param(c).query(String.class).list())
				.containsExactly("manual");
		assertThat(jdbc.sql("SELECT jid FROM fato WHERE conversa_id = ? LIMIT 1").param(c).query(String.class).single())
				.isEqualTo(CLIENTE);
		semCerebroNemMensagem();
	}

	// port: test_individual_anotar_multilinha_sem_recuo
	@Test
	void ca08_22_anotar_multilinha_grava_o_texto_inteiro_no_individual() {
		prepara();
		assertThat(comando("ANOTAR linha um\nlinha dois")).isEqualTo("Anotado como fato 1.");
		assertThat(fatos(c)).containsExactly("linha um\nlinha dois");
	}

	// port: test_anotar_multilinha_do_admin_em_grupo_grava_recuado
	@Test
	void ca08_22_anotar_multilinha_do_admin_em_grupo_grava_recuado_na_conversa_do_grupo() {
		long g = grupo(GRUPO, true);
		jdbc.sql("INSERT INTO admin (jid, criado_em) VALUES (?, '2026-10-01T00:00:00')").param(ADMIN).update();
		assertThat(respostaA(msg(GRUPO).participant(ADMIN).texto("ANOTAR linha um\nlinha dois"))).isEqualTo("Anotado como fato 1.");
		assertThat(fatos(g)).containsExactly("linha um\n  linha dois");
	}

	@Test
	void ca08_22_memoria_sem_fatos_e_com_fatos_na_ordem() {
		prepara();
		assertThat(comando("MEMORIA")).isEqualTo("Ainda não guardei nenhum fato.");
		semearFato(c, "que eu moro em Recife");
		semearFato(c, "prefiro chá 🍵");
		assertThat(comando("memória.")).isEqualTo("Fatos guardados:\n1. que eu moro em Recife\n2. prefiro chá 🍵");
		assertThat(comando("MEMÓRIA")).isEqualTo("Fatos guardados:\n1. que eu moro em Recife\n2. prefiro chá 🍵");
		assertThat(comando("Memoria!")).startsWith("Fatos guardados:");
		semCerebroNemMensagem();
	}

	@Test
	void ca08_22_esquecer_sem_fatos_responde_nao_ha_fatos() {
		prepara();
		assertThat(comando("ESQUECER")).isEqualTo("Não há fatos guardados para esquecer.");
		assertThat(comando("ESQUECER 1")).isEqualTo("Não há fatos guardados para esquecer.");
		// port: test_esquecer_gigante_sem_fatos
		assertThat(comando("ESQUECER " + "9".repeat(4301))).isEqualTo("Não há fatos guardados para esquecer.");
	}

	// port: test_esquecer_sem_argumento_com_fatos, test_esquecer_fora_do_intervalo, test_esquecer_digito_unicode_nao_ascii
	@ParameterizedTest
	@ValueSource(strings = {"", "0", "2", "-1", "abc", "1.5", "99999999999999999999999", "²", "1 2", "1,2", "⑴", "Ⅰ", "½", "0x1", "1e0", "+1"})
	void ca08_22_esquecer_invalido_responde_o_uso_e_nao_apaga(String arg) {
		prepara();
		semearFato(c, "gosta de café");
		assertThat(comando("ESQUECER " + arg)).isEqualTo("Uso: ESQUECER <número de 1 a 1>. Mande MEMORIA para ver a lista.");
		assertThat(fatos(c)).containsExactly("gosta de café");
		semCerebroNemMensagem();
	}

	// port: test_esquecer_variantes_aceitas e test_esquecer_digito_arabe_indico
	@ParameterizedTest
	@ValueSource(strings = {"1", "01", "1.", "1!", " 1 ", "１", "١", "001", "1;", "1?"})
	void ca08_22_esquecer_variantes_validas_apagam_o_fato_1(String arg) {
		prepara();
		semearFato(c, "gosta de café");
		assertThat(comando("ESQUECER " + arg)).isEqualTo("Esqueci: gosta de café");
		assertThat(fatos(c)).isEmpty();
	}

	static List<Object[]> limiteDeDigitos() {
		String z = "0", nove = "9";
		return List.of(
				new Object[]{nove.repeat(4300), false}, new Object[]{nove.repeat(4301), false},
				new Object[]{z.repeat(4299) + "1", true}, new Object[]{z.repeat(4300) + "1", false},
				new Object[]{z.repeat(4299) + "2", false}, new Object[]{z.repeat(4300), false},
				new Object[]{z.repeat(4301), false}, new Object[]{z.repeat(4299) + "1.", true},
				new Object[]{z.repeat(4300) + "1!", false}, new Object[]{"١".repeat(4301), false},
				new Object[]{"١".repeat(4300), false}, new Object[]{"00", false}, new Object[]{"5000x", false});
	}

	// port: test_esquecer_limite_de_digitos, test_esquecer_numero_gigante_decimal
	@ParameterizedTest
	@MethodSource("limiteDeDigitos")
	void ca08_22_esquecer_com_mais_de_4300_digitos_vira_zero(String arg, boolean apaga) {
		prepara();
		semearFato(c, "gosta de café");
		String r = comando("ESQUECER " + arg);
		if (apaga) {
			assertThat(r).isEqualTo("Esqueci: gosta de café");
			assertThat(fatos(c)).isEmpty();
		}
		else {
			assertThat(r).startsWith("Uso: ESQUECER");
			assertThat(fatos(c)).hasSize(1);
		}
		assertThat(cerebro.chamadas()).isEmpty();
	}

	@Test
	void ca08_22_esquecer_gigante_com_cinco_mil_digitos_responde_o_uso() {
		prepara();
		semearFato(c, "gosta de café");
		assertThat(comando("ESQUECER " + "9".repeat(5000))).startsWith("Uso: ESQUECER");
		assertThat(fatos(c)).hasSize(1);
	}

	@Test
	void ca08_22_esquecer_apaga_o_n_certo_e_so_da_conversa_certa() {
		prepara();
		long outro = autorizada(TERCEIRO);
		semearFato(c, "um");
		semearFato(c, "dois");
		semearFato(c, "tres");
		semearFato(outro, "do outro");
		assertThat(comando("ESQUECER 2")).isEqualTo("Esqueci: dois");
		assertThat(fatos(c)).containsExactly("um", "tres");
		assertThat(comando("ESQUECER 3")).isEqualTo("Uso: ESQUECER <número de 1 a 2>. Mande MEMORIA para ver a lista.");
		assertThat(fatos(outro)).containsExactly("do outro");
	}

	// port: test_comandos_isolados_por_jid
	@Test
	void ca08_22_comandos_isolados_por_jid() {
		prepara();
		long outro = autorizada(TERCEIRO);
		comando("ANOTAR segredo do Abner");
		assertThat(respostaA(msg(TERCEIRO).texto("MEMORIA"))).isEqualTo("Ainda não guardei nenhum fato.");
		assertThat(respostaA(msg(TERCEIRO).texto("ESQUECER 1"))).isEqualTo("Não há fatos guardados para esquecer.");
		assertThat(fatos(c)).hasSize(1);
		assertThat(fatos(outro)).isEmpty();
		assertThat(envios().getLast().number()).isEqualTo(TERCEIRO);
	}

	@Test
	void ca08_22_comando_nao_chama_digitando() { // port: test_comando_e_limite_nao_mandam_digitando
		prepara();
		comando("ANOTAR x");
		comando("MEMORIA");
		assertThat(evo.chamadas("presence")).isEmpty();
	}

	@Test
	void ca08_22_texto_comum_que_parece_comando_no_meio_vai_ao_cerebro() {
		prepara();
		postar(msg(CLIENTE).texto("quero ANOTAR uma coisa"));
		postar(msg(CLIENTE).texto("por favor, memoria"));
		esperarCerebro(2);
		assertThat(envios()).isEmpty();
		assertThat(fatos(c)).isEmpty();
	}

	// port: test_imagem_com_legenda_comando_nao_executa (aqui o texto cru ao cérebro) e exceção no comando
	@Test
	void ca08_22_excecao_no_comando_responde_deu_problema_e_loga_error() {
		prepara();
		PostgresDeTeste.tirarTabela("fato");
		assertThat(comando("MEMORIA")).isEqualTo("Deu problema ao executar o comando.");
		assertThat(log.tem("ERROR", "Falha no comando")).as(log.tudo()).isTrue();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	// --- CA08.23: comandos em grupo ---

	private long grupoComAdmin() {
		long g = grupo(GRUPO, true);
		jdbc.sql("INSERT INTO admin (jid, criado_em) VALUES (?, '2026-10-01T00:00:00')").param(ADMIN).update();
		return g;
	}

	// port: test_grupo_nao_admin_comando_vira_texto
	@Test
	void ca08_23_nao_admin_em_grupo_manda_o_texto_ao_cerebro() {
		long g = grupoComAdmin();
		postar(msg(GRUPO).participant(MEMBRO).texto("ANOTAR que eu mando aqui"));
		esperarCerebro(1);
		assertThat(fatos(g)).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo("ANOTAR que eu mando aqui");
	}

	// port: test_grupo_admin_usa_comando_no_jid_do_grupo
	@Test
	void ca08_23_admin_executa_e_o_fato_vai_para_a_conversa_do_grupo() {
		long g = grupoComAdmin();
		long pessoal = autorizada(ADMIN);
		assertThat(respostaA(msg(GRUPO).participant(ADMIN).texto("ANOTAR reunião às segundas"))).isEqualTo("Anotado como fato 1.");
		assertThat(fatos(g)).containsExactly("reunião às segundas");
		assertThat(fatos(pessoal)).isEmpty();
		assertThat(envios().getFirst().number()).isEqualTo(GRUPO);
		assertThat(cerebro.chamadas()).isEmpty();
	}

	// port: test_grupo_admin_por_lid_com_participant_alt, test_admin_por_participant_alt_executa_esquecer
	@Test
	void ca08_23_admin_vindo_do_participant_alt_quando_o_participant_e_lid() {
		long g = grupoComAdmin();
		semearFato(g, "fato do grupo");
		assertThat(respostaA(msg(GRUPO).participant("777@lid").participantAlt(ADMIN).texto("ESQUECER 1"))).isEqualTo("Esqueci: fato do grupo");
		assertThat(fatos(g)).isEmpty();
	}

	static List<Object[]> autoresQueNaoSaoAdmin() {
		return List.of(
				new Object[]{"5500000000014@S.WHATSAPP.NET"}, new Object[]{"5500000000014@s.whatsapp.net\n"},
				new Object[]{" 5500000000014@s.whatsapp.net"}, new Object[]{"5500000000014@s.whatsapp.net\u0000"},
				new Object[]{"٥٥٠٠٠٠٠٠٠٠٠٠١٤@s.whatsapp.net"}, new Object[]{"5500000000014"},
				new Object[]{"5500000000014@g.us"});
	}

	// port: test_participant_parecido_com_admin_nao_executa_comando
	@ParameterizedTest
	@MethodSource("autoresQueNaoSaoAdmin")
	void ca08_23_participant_parecido_com_admin_nao_executa_comando(String participant) {
		long g = grupoComAdmin();
		semearFato(g, "fato do grupo");
		postar(msg(GRUPO).participant(participant).texto("ESQUECER 1"));
		esperarCerebro(1);
		assertThat(fatos(g)).containsExactly("fato do grupo");
		assertThat(envios()).isEmpty();
	}

	// port: test_participant_tipos_estranhos, test_autor_vazio_nao_executa_comando e test_linha_admin_vazia_nao_libera_comando_para_autor_invalido
	@ParameterizedTest
	@ValueSource(strings = {"x", "999@lid", "5500000000014@g.us"})
	void ca08_23_autor_invalido_ou_vazio_nao_e_admin_nem_com_linha_de_admin_vazia(String participant) {
		long g = grupoComAdmin();
		jdbc.sql("INSERT INTO admin (jid, criado_em) VALUES ('', '2026-10-01T00:00:00')").update();
		semearFato(g, "fato do grupo");
		postar(msg(GRUPO).participant(participant).texto("ESQUECER 1"));
		esperarCerebro(1);
		assertThat(fatos(g)).hasSize(1);
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca08_23_sem_participant_e_participant_alt_lixo_nao_executam() {
		long g = grupoComAdmin();
		semearFato(g, "fato do grupo");
		postar(msg(GRUPO).texto("ESQUECER 1"));
		postar(msg(GRUPO).participant("999@lid").participantAlt(5500000000014L).texto("ESQUECER 1"));
		postar(msg(GRUPO).participant("999@lid").participantAlt("5500000000014@S.WHATSAPP.NET").texto("ESQUECER 1"));
		postar(msg(GRUPO).participant("999@lid").texto("ESQUECER 1"));
		esperarCerebro(4);
		assertThat(fatos(g)).hasSize(1);
	}

	// port: test_admin_direto_com_alt_lixo_continua_admin e test_participant_valido_nao_admin_com_alt_admin_nao_escala
	@Test
	void ca08_23_admin_direto_com_alt_lixo_continua_admin_e_nao_admin_com_alt_admin_nao_escala() {
		long g = grupoComAdmin();
		semearFato(g, "fato do grupo");
		assertThat(respostaA(msg(GRUPO).participant(ADMIN).participantAlt("lixo").texto("MEMORIA"))).startsWith("Fatos guardados:");
		postar(msg(GRUPO).participant(MEMBRO).participantAlt(ADMIN).texto("ESQUECER 1"));
		esperarCerebro(1);
		assertThat(fatos(g)).hasSize(1);
	}

	// port: test_admin_removido_via_api_perde_comando_por_alt
	@Test
	void ca08_23_admin_removido_perde_o_comando() {
		long g = grupoComAdmin();
		assertThat(respostaA(msg(GRUPO).participant(ADMIN).texto("MEMORIA"))).isEqualTo("Ainda não guardei nenhum fato.");
		jdbc.sql("DELETE FROM admin WHERE jid = ?").param(ADMIN).update();
		postar(msg(GRUPO).participant(ADMIN).texto("ANOTAR depois de removido"));
		esperarCerebro(1);
		assertThat(fatos(g)).isEmpty();
	}

	// port: test_grupo_admin_com_mencao_e_comando
	@Test
	void ca08_23_admin_com_mencao_e_comando_em_grupo_sem_responder_sempre() {
		long g = grupo(GRUPO, false);
		jdbc.sql("INSERT INTO admin (jid, criado_em) VALUES (?, '2026-10-01T00:00:00')").param(ADMIN).update();
		assertThat(respostaA(msg(GRUPO).participant(ADMIN).mencionando("@" + TEL1 + " ANOTAR churrasco sábado", JID1)))
				.isEqualTo("Anotado como fato 1.");
		assertThat(fatos(g)).containsExactly("churrasco sábado");
	}

	// port: test_esquecer_com_numero_na_linha_seguinte_em_grupo
	@Test
	void ca08_23_esquecer_com_o_numero_na_linha_seguinte_em_grupo() {
		long g = grupoComAdmin();
		semearFato(g, "fato do grupo");
		assertThat(respostaA(msg(GRUPO).participant(ADMIN).texto("ESQUECER\n1"))).isEqualTo("Esqueci: fato do grupo");
		assertThat(fatos(g)).isEmpty();
	}

	@Test
	void ca08_23_comando_de_admin_em_grupo_nao_grava_mensagem() {
		long g = grupoComAdmin();
		comandoNoGrupo("ANOTAR x");
		comandoNoGrupo("MEMORIA");
		assertThat(contar("mensagem", "conversa_id = ?", g)).isZero();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	private void comandoNoGrupo(String t) {
		respostaA(msg(GRUPO).participant(ADMIN).texto(t));
	}
}
