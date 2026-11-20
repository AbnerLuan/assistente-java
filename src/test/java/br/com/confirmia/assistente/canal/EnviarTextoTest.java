package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CA08.2, CA08.4 e CA08.5: o envio com sucesso, o 2xx sem key.id e o registro que falha. Tudo contra a EvolutionFalsa no
 * loopback. Fonte: canal.py:199-232, test_spec02_canal.py (envio_sem_key_id, envio_ok_mas_registro_falha, unicode).
 */
@Timeout(60)
class EnviarTextoTest extends BaseComEvolution {

	private static final String DESTINO = "5500000000002@s.whatsapp.net";

	@Test
	void ca08_2_envio_com_sucesso_faz_o_post_certo_e_registra_antes_de_voltar() {
		long conversa = autorizada(DESTINO);
		var canal = canal(idPrincipal);
		var envio = enviar(canal, idPrincipal, DESTINO, "olá 👋", conversa);

		assertThat(envio).isEqualTo(new Envio(true, "BOT1"));
		assertThat(envio.ok()).isTrue();
		assertThat(envio.incerto()).isFalse();
		assertThat(envio.recusado()).isFalse();
		var pedidos = evo.chamadas("sendtext");
		assertThat(pedidos).hasSize(1);
		var p = pedidos.getFirst();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo("/message/sendText/" + principal());
		assertThat(p.header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
		assertThat(p.json().propertyNames()).containsExactlyInAnyOrder("number", "text");
		assertThat(p.json().get("number").asString()).isEqualTo(DESTINO);
		assertThat(p.json().get("text").asString()).isEqualTo("olá 👋");
		// o registro já está lá quando o enviarTexto volta (garantia 9)
		var linhas = jdbc.sql("SELECT numero_id, wa_msg_id, conversa_id, enviada_em FROM mensagem_enviada").query().listOfRows();
		assertThat(linhas).hasSize(1);
		assertThat(((Number) linhas.getFirst().get("numero_id")).longValue()).isEqualTo(idPrincipal);
		assertThat(linhas.getFirst().get("wa_msg_id")).isEqualTo("BOT1");
		assertThat(((Number) linhas.getFirst().get("conversa_id")).longValue()).isEqualTo(conversa);
		assertThat(linhas.getFirst().get("enviada_em")).isEqualTo(agoraMais(0));
	}

	@Test
	void ca08_2_a_apikey_vai_so_no_header_e_nada_sai_para_fora_da_falsa() {
		autorizada(DESTINO);
		enviar(canal(idPrincipal), idPrincipal, DESTINO, "oi", null);
		assertThat(evo.chamadas("sendtext")).hasSize(1);
		var p = evo.chamadas("sendtext").getFirst();
		assertThat(p.corpo()).doesNotContain(EvolutionFalsa.CHAVE);
		assertThat(p.caminho()).doesNotContain(EvolutionFalsa.CHAVE);
		assertThat(evo.semChave()).isEmpty();
	}

	@Test
	void ca08_2_conversa_id_nulo_grava_null() {
		enviar(canal(idPrincipal), idPrincipal, DESTINO, "sem conversa", null);
		var linhas = jdbc.sql("SELECT wa_msg_id, conversa_id FROM mensagem_enviada").query().listOfRows();
		assertThat(linhas).hasSize(1);
		assertThat(linhas.getFirst().get("conversa_id")).isNull();
	}

	// port: test_envio_com_unicode_e_texto_enorme
	@Test
	void ca08_2_texto_de_60_mil_caracteres_com_emoji_e_acentos_chega_igual() {
		String bloco = "ação çãõ é 🎉🔥 مرحبا ‍👨‍👩 ";
		String texto = bloco.repeat(60_000 / bloco.length() + 1).substring(0, 60_000);
		// não corta um par substituto ao meio: o corpo do teste tem de ser texto válido
		if (Character.isHighSurrogate(texto.charAt(texto.length() - 1))) {
			texto = texto.substring(0, texto.length() - 1);
		}
		var envio = enviar(canal(idPrincipal), idPrincipal, DESTINO, texto, null);
		assertThat(envio.ok()).isTrue();
		assertThat(evo.chamadas("sendtext").getFirst().json().get("text").asString()).isEqualTo(texto);
		assertThat(evo.chamadas("sendtext").getFirst().json().get("text").asString().length()).isGreaterThanOrEqualTo(59_999);
	}

	@Test
	void ca08_2_o_mesmo_key_id_devolvido_de_novo_grava_uma_linha_so() {
		// o UNIQUE(numero_id, wa_msg_id) com ON CONFLICT DO NOTHING (db.py:719-724): o 2o INSERT do BOT1 não falha nem duplica
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'BOT1', NULL, "
				+ "'2026-10-01T00:00:00')").param(idPrincipal).update();
		var envio = enviar(canal(idPrincipal), idPrincipal, DESTINO, "oi", null);
		assertThat(envio).isEqualTo(new Envio(true, "BOT1"));
		assertThat(contar("mensagem_enviada", "numero_id = ? AND wa_msg_id = 'BOT1'", idPrincipal)).isEqualTo(1);
		assertThat(log.tem("ERROR", "Falha ao registrar o envio")).isFalse();
	}

	@Test
	void ca08_2_o_registro_e_por_numero_o_mesmo_id_em_dois_numeros_nao_colide() {
		long beta = numeroBeta();
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'BOT1', NULL, "
				+ "'2026-10-01T00:00:00')").param(beta).update();
		enviar(canal(idPrincipal), idPrincipal, DESTINO, "oi", null);
		assertThat(enviadasRegistradas(idPrincipal)).containsExactly("BOT1");
		assertThat(enviadasRegistradas(beta)).containsExactly("BOT1");
	}

	// port: test_ca02_13_envio_sem_key_id
	@ParameterizedTest
	@ValueSource(strings = { "sem_key_id", "key_vazio", "key_numerico", "nao_json" })
	void ca08_4_resposta_2xx_sem_key_id_valido_e_ok_sem_id_e_fica_em_duvida(String modo) {
		evo.falhar("sendtext", modo);
		autorizada(DESTINO);
		var envio = enviar(canal(idPrincipal), idPrincipal, DESTINO, "oi sem id", null);

		assertThat(envio).isEqualTo(new Envio(true, null));
		assertThat(envio.waMsgId()).isNull();
		assertThat(log.tem("WARNING", "A Evolution não devolveu o key.id do envio para " + DESTINO
				+ ": o eco será reconhecido pelo texto")).isTrue();
		assertThat(enviadasRegistradas(idPrincipal)).isEmpty();
		assertThat(emDuvida.quantos()).isEqualTo(1);
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, DESTINO, "oi sem id")).isTrue();
		assertThat(emDuvida.quantos()).isZero();
	}

	// port: test_envio_ok_mas_registro_falha_continua_valendo
	@Test
	void ca08_5_registro_que_falha_nao_derruba_o_envio() {
		jdbc.sql("CREATE TRIGGER registro_falha BEFORE INSERT ON mensagem_enviada BEGIN SELECT RAISE(ABORT, 'falha sintetica'); END")
			.update();
		var envio = enviar(canal(idPrincipal), idPrincipal, DESTINO, "oi", null);

		assertThat(envio).isEqualTo(new Envio(true, "BOT1"));
		assertThat(envio.waMsgId()).isEqualTo("BOT1");
		assertThat(log.tem("ERROR", "Falha ao registrar o envio BOT1 para " + DESTINO)).isTrue();
		assertThat(enviadasRegistradas(idPrincipal)).isEmpty();
		// a mensagem saiu mesmo assim, e não é "em dúvida": o id veio
		assertThat(evo.chamadas("sendtext")).hasSize(1);
		assertThat(emDuvida.quantos()).isZero();
	}

	@Test
	void ca08_5_a_conexao_do_banco_nao_fica_presa_durante_o_post() {
		// pool de 1 (spec 03): se o canal segurasse a conexão durante o HTTP, o gancho (que consulta o banco) travaria
		evo.antesDeResponderSendText((pedido, id) -> assertThat(contar("numero", "id = ?", idPrincipal)).isEqualTo(1));
		var envio = enviar(canal(idPrincipal), idPrincipal, DESTINO, "oi", null);
		assertThat(envio.ok()).isTrue();
	}

	@Test
	void ca08_2_dois_destinos_dois_registros_com_os_ids_na_ordem() {
		var canal = canal(idPrincipal);
		enviar(canal, idPrincipal, DESTINO, "um", null);
		enviar(canal, idPrincipal, CLIENTE, "dois", null);
		assertThat(enviadasRegistradas(idPrincipal)).containsExactly("BOT1", "BOT2");
		assertThat(textosEnviados()).containsExactly("um", "dois");
	}
}
