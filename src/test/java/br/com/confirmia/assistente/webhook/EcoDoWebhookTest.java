package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * CA03.11 (PESSOAL): fromMe com key.id em mensagem_enviada do próprio número é eco e não é tratado; fromMe sem registro
 * (o celular) também não; a conversa é relida dentro do lock (apagada no meio, não trata).
 * Fonte: roteamento.py:376-424, db.py:718-752.
 */
@Timeout(60)
class EcoDoWebhookTest extends BaseDaConversa {

	@Test
	void ca03_11_deMim_com_key_id_em_mensagem_enviada_do_proprio_numero_e_eco_e_nao_e_tratado() {
		long c = semearConversa(idDoPrincipal, CLIENTE);
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'WAECO', ?, "
				+ "'2026-10-01T00:00:00')").params(idDoPrincipal, c).update();
		postar(msg(CLIENTE, "WAECO").deMim().texto("resposta do agente"));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		assertThat(eventosRegistrados(idDoPrincipal, "WAECO")).isEqualTo(1);
		// port: test_ca02_4_eco_do_envio_nao_chama_anthropic
	}

	@Test
	void ca03_11_deMim_sem_registro_e_o_celular_e_tambem_nao_e_tratado_nem_vira_pendente() {
		semearConversa(idDoPrincipal, CLIENTE);
		postar(msg(CLIENTE, "WACEL").deMim().texto("escrevi do celular"));
		postar(msg(TERCEIRO, "WACEL2").deMim().texto("eu escrevendo do celular"));
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		assertThat(conversasDe(idDoPrincipal, TERCEIRO)).isZero();
		// port: test_ca02_4_fromme_sem_registro_tambem_ignorado_e_sem_pendente
	}

	@Test
	void ca03_11_deMim_sem_key_id_tambem_nao_e_tratado() {
		semearConversa(idDoPrincipal, CLIENTE);
		postar(msg(CLIENTE, null).deMim());
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
	}

	@Test
	void ca03_11_deMim_com_key_id_so_registrado_em_outro_numero_nao_e_eco_deste_mas_tambem_nao_e_tratado() {
		long b = numeroB();
		semearConversa(idDoPrincipal, CLIENTE);
		registrarEnviada(b, "WADOB");
		postar(msg(CLIENTE, "WADOB").deMim());
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
	}

	@Test
	void ca03_11_a_mensagem_do_contato_logo_depois_do_eco_continua_sendo_tratada() {
		semearConversa(idDoPrincipal, CLIENTE);
		registrarEnviada(idDoPrincipal, "WAECO");
		postar(msg(CLIENTE, "WAECO").deMim());
		postar(msg(CLIENTE, "WACLIENTE"));
		esperarAte(() -> registro.ids().size() == 1, 10);
		aquietar();
		assertThat(registro.ids()).containsExactly("WACLIENTE");
	}

	@Test
	void ca03_11_eco_que_chega_antes_do_retorno_do_envio_espera_o_lock_e_so_e_avaliado_depois() {
		// o "envio" é o tratador segurando o lock da conversa; o eco chega com o id que o envio vai gravar
		long c = semearConversa(idDoPrincipal, CLIENTE);
		var segura = registro.segurarOPrimeiro();
		postar(msg(CLIENTE, "WAPERGUNTA"));
		assertThat(segura.aguardarEntrada()).isTrue();
		postar(msg(CLIENTE, "WAECO").deMim().texto("resposta"));
		esperarAte(() -> eventosRegistrados(idDoPrincipal, "WAECO") == 1, 10);
		dormir(300);
		// o eco está parado no lock da conversa
		assertThat(locks.ocupado(idDoPrincipal, CLIENTE)).isTrue();
		// o envio volta e grava o registro; só então o lock é solto
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'WAECO', ?, "
				+ "'2026-10-01T00:00:00')").params(idDoPrincipal, c).update();
		segura.liberar();
		aquietar();
		assertThat(registro.ids()).containsExactly("WAPERGUNTA");
		assertThat(locks.quantos()).isZero();
		// port: test_eco_reconhecido_mesmo_chegando_antes_do_retorno_do_envio
	}

	@Test
	void ca03_11_conversa_apagada_enquanto_a_mensagem_espera_o_lock_nao_e_tratada() {
		long c = semearConversa(idDoPrincipal, CLIENTE);
		var segura = registro.segurarOPrimeiro();
		postar(msg(CLIENTE, "WAPRIMEIRA"));
		assertThat(segura.aguardarEntrada()).isTrue();
		postar(msg(CLIENTE, "WAATRASADA"));
		esperarAte(() -> eventosRegistrados(idDoPrincipal, "WAATRASADA") == 1, 10);
		dormir(300);
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(c).update();
		segura.liberar();
		aquietar();
		assertThat(registro.ids()).containsExactly("WAPRIMEIRA");
		// apagada dentro do lock não vira pendente de novo: a mensagem só é descartada
		assertThat(conversasDe(idDoPrincipal, CLIENTE)).isZero();
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_11_a_conversa_e_relida_dentro_do_lock_e_o_tratador_recebe_o_id_da_conversa_atual() {
		long antiga = semearConversa(idDoPrincipal, CLIENTE);
		var segura = registro.segurarOPrimeiro();
		postar(msg(CLIENTE, "WAPRIMEIRA"));
		assertThat(segura.aguardarEntrada()).isTrue();
		postar(msg(CLIENTE, "WAATRASADA"));
		esperarAte(() -> eventosRegistrados(idDoPrincipal, "WAATRASADA") == 1, 10);
		dormir(300);
		// apagada e recriada com outro id enquanto espera: a leitura de dentro do lock pega a nova
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(antiga).update();
		long nova = semearConversa(idDoPrincipal, CLIENTE);
		assertThat(nova).isNotEqualTo(antiga);
		segura.liberar();
		esperarAte(() -> registro.ids().size() == 2, 10);
		var atrasada = registro.recebidas().get(1);
		assertThat(atrasada.waMsgId()).isEqualTo("WAATRASADA");
		assertThat(atrasada.conversaId()).isEqualTo(nova);
	}

	@Test
	void ca03_11_apagar_a_conversa_mantem_o_eco_reconhecido() {
		long c = semearConversa(idDoPrincipal, CLIENTE);
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'W1', ?, "
				+ "'2026-10-01T00:00:00')").params(idDoPrincipal, c).update();
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(c).update();
		assertThat(jdbc.sql("SELECT conversa_id FROM mensagem_enviada WHERE wa_msg_id = 'W1'").query().listOfRows().get(0)
				.get("conversa_id")).isNull();
		// sem conversa, o eco (fromMe) não vira pendente e não é tratado
		postar(msg(CLIENTE, "W1").deMim());
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		assertThat(conversasDe(idDoPrincipal, CLIENTE)).isZero();
		// port: test_apagar_conversa_mantem_eco_reconhecido
	}
}
