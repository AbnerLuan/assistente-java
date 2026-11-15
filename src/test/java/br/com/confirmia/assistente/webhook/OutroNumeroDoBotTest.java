package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA03.8 (PESSOAL): mensagem cujo key.id está em mensagem_enviada de qualquer número, ou cujo autor é telefone/LID de
 * algum número cadastrado, é ignorada (sem pendente, sem tratamento), e a conferência se repete dentro do lock.
 * Fonte: roteamento.py:33-35 e 376-382, 408-413; numeros.py:237-257; db.py:743-748.
 */
@Timeout(60)
class OutroNumeroDoBotTest extends BaseDaConversa {

	// --- pelo key.id (db.enviada_por_algum_numero) ---

	@Test
	void ca03_8_key_id_enviado_por_outro_numero_sem_conversa_nao_vira_pendente() {
		long b = numeroB();
		registrarEnviada(b, "WAENVIADO");
		postar(msg(TERCEIRO, "WAENVIADO"));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		assertThat(conversasDe(idDoPrincipal, TERCEIRO)).isZero();
		// o dedupe vem antes do filtro: o evento fica registrado
		assertThat(eventosRegistrados(idDoPrincipal, "WAENVIADO")).isEqualTo(1);
		// port: test_ca02_14_individual_sem_conversa_nao_vira_pendente
	}

	@Test
	void ca03_8_key_id_enviado_por_outro_numero_com_conversa_nao_e_tratado() {
		long b = numeroB();
		semearConversa(idDoPrincipal, CLIENTE);
		registrarEnviada(b, "WAENVIADO");
		postar(msg(CLIENTE, "WAENVIADO"));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
	}

	@Test
	void ca03_8_key_id_enviado_pelo_proprio_numero_e_nao_deMim_tambem_e_ignorado() {
		// enviada_por_algum_numero olha todos os números, o próprio inclusive
		semearConversa(idDoPrincipal, CLIENTE);
		registrarEnviada(idDoPrincipal, "WAPROPRIO");
		postar(msg(CLIENTE, "WAPROPRIO"));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
	}

	@Test
	void ca03_8_controle_key_id_nao_registrado_e_tratado() {
		long b = numeroB();
		semearConversa(idDoPrincipal, CLIENTE);
		registrarEnviada(b, "WAOUTRO");
		postar(msg(CLIENTE, "WADESTE"));
		esperarAte(() -> registro.ids().size() == 1, 10);
		assertThat(registro.ids()).containsExactly("WADESTE");
	}

	// --- pelo autor (numeros.autor_e_do_bot) ---

	@ParameterizedTest
	@ValueSource(strings = { "5500000000002@s.whatsapp.net", "5500000000002:7@s.whatsapp.net", "5500000000002:0@s.whatsapp.net" })
	void ca03_8_individual_do_telefone_de_outro_numero_nao_vira_pendente(String remoto) {
		numeroB();
		postar(msg(remoto));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		assertThat(conversasDe(idDoPrincipal, remoto)).isZero();
		// port: test_ca02_14_individual_sem_conversa_nao_vira_pendente
	}

	@Test
	void ca03_8_individual_lid_com_alt_do_telefone_de_outro_numero_nao_vira_pendente() {
		numeroB();
		postar(msg(LID2).chave("remoteJidAlt", JID2));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		assertThat(conversasDe(idDoPrincipal, JID2)).isZero();
		assertThat(conversasDe(idDoPrincipal, LID2)).isZero();
	}

	@Test
	void ca03_8_individual_pelo_lid_conhecido_mesmo_com_alt_de_outro_telefone() {
		long b = numeroB();
		jdbc.sql("UPDATE numero SET bot_lid = ? WHERE id = ?").params(LID2, b).update();
		postar(msg(LID2).chave("remoteJidAlt", HUMANO));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		assertThat(conversasDe(idDoPrincipal, HUMANO)).isZero();
	}

	@Test
	void ca03_8_individual_do_proprio_telefone_do_numero_tambem_e_do_bot() {
		// ids_de_todos_os_numeros inclui o próprio número
		postar(msg(JID1));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		assertThat(conversasDe(idDoPrincipal, JID1)).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = { "participant:5500000000002@s.whatsapp.net", "participant:5500000000002:12@s.whatsapp.net",
			"participant:5500000000002:0@s.whatsapp.net", "participant:100000000000002@lid",
			"participant:100000000000002:3@lid", "participantAlt:100000000000002@lid" })
	void ca03_8_grupo_com_autor_de_outro_numero_nao_e_tratado(String autor) {
		long b = numeroB();
		jdbc.sql("UPDATE numero SET bot_lid = ? WHERE id = ?").params(LID2, b).update();
		semearGrupo(idDoPrincipal, GRUPO);
		String campo = autor.substring(0, autor.indexOf(':'));
		postar(msg(GRUPO).chave(campo, autor.substring(autor.indexOf(':') + 1)));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		// port: test_ca02_14_autor_em_grupo_por_telefone_lid_e_aparelho
	}

	@Test
	void ca03_8_grupo_participant_lid_desconhecido_com_alt_do_telefone_de_outro_numero() {
		numeroB();
		semearGrupo(idDoPrincipal, GRUPO);
		postar(msg(GRUPO).participant("999999999@lid").chave("participantAlt", JID2));
		postar(msg(GRUPO).participant("999999999@lid").chave("participantAlt", TEL2 + ":5@s.whatsapp.net"));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
	}

	@Test
	void ca03_8_grupo_sem_conversa_com_autor_de_outro_numero_nao_vira_pendente() {
		numeroB();
		postar(msg(GRUPO).participant(JID2));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		assertThat(conversasDe(idDoPrincipal, GRUPO)).isZero();
	}

	@Test
	void ca03_8_numero_inativo_continua_reconhecido() {
		semearNumero("c", "C", 0, 0, "desconhecido", null, TEL3);
		semearGrupo(idDoPrincipal, GRUPO);
		postar(msg(GRUPO).participant(JID3));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		// port: test_ca02_14_numero_inativo_continua_reconhecido
	}

	@Test
	void ca03_8_numero_do_outro_perfil_cadastrado_tambem_conta() {
		semearNumero("atend-x", "AX", 0, 1, "desconhecido", null, TEL3);
		postar(msg(JID3));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		assertThat(conversasDe(idDoPrincipal, JID3)).isZero();
	}

	@Test
	void ca03_8_telefone_com_formatacao_no_banco_e_reconhecido() {
		long b = numeroB();
		jdbc.sql("UPDATE numero SET telefone = '+55 (00) 00000-0002' WHERE id = ?").param(b).update();
		semearGrupo(idDoPrincipal, GRUPO);
		postar(msg(GRUPO).participant(JID2));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		// port: test_ca02_14_telefone_com_formatacao_no_banco
	}

	@Test
	void ca03_8_so_lid_cadastrado_e_reconhecido_pelo_lid() {
		long b = semearNumero("b", "B", 0, 1, "desconhecido", null, null);
		jdbc.sql("UPDATE numero SET bot_lid = ? WHERE id = ?").params(LID2, b).update();
		semearGrupo(idDoPrincipal, GRUPO);
		postar(msg(GRUPO).participant(LID2));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		// port: test_ca02_14_telefone_null_com_lid_reconhecido_pelo_lid
	}

	@Test
	void ca03_8_telefone_nulo_ou_vazio_nao_quebra_nem_filtra_o_humano() {
		semearNumero("c", "C", 0, 1, "desconhecido", null, null);
		long x = semearNumero("x", "X", 0, 1, "desconhecido", null, "");
		jdbc.sql("UPDATE numero SET bot_lid = '   ' WHERE id = ?").param(x).update();
		numeroB();
		semearGrupo(idDoPrincipal, GRUPO);
		postar(msg(GRUPO, "WAHUMANO").participant(HUMANO));
		esperarAte(() -> registro.ids().size() == 1, 10);
		postar(msg(GRUPO, "WADOB").participant(JID2));
		aquietar();
		assertThat(registro.ids()).containsExactly("WAHUMANO");
		// port: test_ca02_14_telefone_null_nao_quebra_o_filtro
	}

	@Test
	void ca03_8_humano_parecido_com_outro_numero_nao_e_filtrado() {
		numeroB();
		semearGrupo(idDoPrincipal, GRUPO);
		for (String autor : List.of(TEL2 + "1@s.whatsapp.net", TEL2.substring(0, TEL2.length() - 1) + "@s.whatsapp.net",
				TEL2 + "@g.us")) {
			postar(msg(GRUPO).participant(autor));
		}
		esperarAte(() -> registro.ids().size() == 3, 10);
		// port: test_ca02_14_humano_parecido_nao_e_filtrado
	}

	@Test
	void ca03_8_o_filtro_nao_vale_para_deMim_que_segue_o_caminho_do_eco() {
		// fromMe do próprio número: eco/celular, nunca "outro número"; sem conversa, não vira pendente; nada é tratado
		registrarEnviada(idDoPrincipal, "WAECO");
		semearConversa(idDoPrincipal, CLIENTE);
		postar(msg(CLIENTE, "WAECO").deMim());
		postar(msg(CLIENTE, "WACEL").deMim());
		postar(msg(CLIENTE, "WAOK"));
		esperarAte(() -> registro.ids().size() == 1, 10);
		aquietar();
		assertThat(registro.ids()).containsExactly("WAOK");
		// port: test_ca02_14_filtro_nao_vale_para_fromme
	}

	// --- conferido de novo dentro do lock ---

	@Test
	void ca03_8_key_id_registrado_por_outro_numero_enquanto_a_mensagem_espera_o_lock_e_ignorado() {
		long b = numeroB();
		semearConversa(idDoPrincipal, CLIENTE);
		var segura = registro.segurarOPrimeiro();
		postar(msg(CLIENTE, "WAPRIMEIRA"));
		assertThat(segura.aguardarEntrada()).as("a primeira entrou no tratador, segurando o lock").isTrue();
		esperarAte(() -> locks.ocupado(idDoPrincipal, CLIENTE), 5);
		// a segunda passa pelo filtro de fora do lock (nada registrado ainda) e espera
		postar(msg(CLIENTE, "WAATRASADA"));
		esperarAte(() -> eventosRegistrados(idDoPrincipal, "WAATRASADA") == 1, 10);
		dormir(200);
		// o sendText do outro número volta e grava o key.id enquanto ela espera
		registrarEnviada(b, "WAATRASADA");
		segura.liberar();
		aquietar();
		assertThat(registro.ids()).containsExactly("WAPRIMEIRA");
		// port: roteamento.py:408-413 (confere de novo depois do lock)
	}

	@Test
	void ca03_8_telefone_do_outro_numero_descoberto_enquanto_a_mensagem_espera_o_lock_e_ignorado() {
		long b = semearNumero("b", "B", 0, 1, "desconhecido", null, null);
		semearConversa(idDoPrincipal, JID2);
		var segura = registro.segurarOPrimeiro();
		postar(msg(JID2, "WAPRIMEIRA"));
		assertThat(segura.aguardarEntrada()).isTrue();
		postar(msg(JID2, "WAATRASADA"));
		esperarAte(() -> eventosRegistrados(idDoPrincipal, "WAATRASADA") == 1, 10);
		dormir(200);
		// ids_do_bot descobre o telefone do b agora: o autor (JID2) passa a ser de um número do bot
		jdbc.sql("UPDATE numero SET telefone = ? WHERE id = ?").params(TEL2, b).update();
		segura.liberar();
		aquietar();
		assertThat(registro.ids()).containsExactly("WAPRIMEIRA");
	}

	@Test
	void ca03_8_dentro_do_lock_controle_sem_mudanca_a_segunda_e_tratada() {
		numeroB();
		semearConversa(idDoPrincipal, CLIENTE);
		var segura = registro.segurarOPrimeiro();
		postar(msg(CLIENTE, "WAPRIMEIRA"));
		assertThat(segura.aguardarEntrada()).isTrue();
		postar(msg(CLIENTE, "WASEGUNDA"));
		esperarAte(() -> eventosRegistrados(idDoPrincipal, "WASEGUNDA") == 1, 10);
		segura.liberar();
		esperarAte(() -> registro.ids().size() == 2, 10);
		assertThat(registro.ids()).containsExactly("WAPRIMEIRA", "WASEGUNDA");
	}
}
