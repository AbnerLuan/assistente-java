package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * CA14.19 (garantia 3, D10): o mesmo cliente em atend-a e atend-b e duas conversas no mesmo numero. Nenhuma rota de A devolve texto de
 * B; bloquear/desbloquear/apagar/PUT config em A nao mudam nenhuma linha de B (comparacao das linhas de B antes e depois); o envio de B
 * sai pela instancia atend-b; reserva que aponta para mensagem de outra conversa nao marca origem_envio.
 */
class IsolamentoDoPainelTest extends BaseDoPainelDoAtendimento {

	long a;
	long b;
	long a2;

	@BeforeEach
	void semear() {
		a = conversaDoAtendimento(numA, CLI, "ia", "Cliente A");
		b = conversaDoAtendimento(numB, CLI, "humano", "Cliente B");
		a2 = conversaDoAtendimento(numA, CLI2, "ia", "Outra A");
		mensagem(a, "user", "[imagem] texto-so-de-A", "2026-10-12T09:00:00", "WA-A");
		mensagem(b, "user", "[imagem] texto-so-de-B", "2026-10-12T09:00:00", "WA-B");
		mensagem(a2, "user", "texto-so-de-A2", "2026-10-12T09:00:00", "WA-A2");
		semearEvento(b, "estado", "ia", "humano", "painel", "{\"segredo\":\"EVENTO-DE-B\"}", "2026-10-12T09:00:01");
		semearPedido(b, "pb", "real", "2026-10-12T09:00:00", "2026-10-12T09:00:02", null, null);
		aguardando(b, "2026-10-12T09:00:00", "motivo-de-B", 0);
		usoDe(b, CLI, 777.0, "2026-10-12T09:00:00");
		config(numB, "grupo_interno_jid", GRUPO_B);
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'BOT-B', ?, '2026-10-12T09:00:00')")
				.params(numB, b).update();
		evo.midia(JPEG);
		evo.corpoDosGrupos("[]");
	}

	private List<Object> linhasDeB() {
		return List.of(
				jdbc.sql("SELECT * FROM conversa WHERE numero_id = ? ORDER BY id").param(numB).query().listOfRows(),
				jdbc.sql("SELECT m.* FROM mensagem m JOIN conversa c ON c.id = m.conversa_id WHERE c.numero_id = ? ORDER BY m.id").param(numB)
						.query().listOfRows(),
				jdbc.sql("SELECT a.* FROM atendimento_conversa a JOIN conversa c ON c.id = a.conversa_id WHERE c.numero_id = ?").param(numB)
						.query().listOfRows(),
				jdbc.sql("SELECT e.* FROM atendimento_evento e JOIN conversa c ON c.id = e.conversa_id WHERE c.numero_id = ?").param(numB)
						.query().listOfRows(),
				jdbc.sql("SELECT p.* FROM atendimento_pedido p JOIN conversa c ON c.id = p.conversa_id WHERE c.numero_id = ?").param(numB)
						.query().listOfRows(),
				jdbc.sql("SELECT u.* FROM uso u JOIN conversa c ON c.id = u.conversa_id WHERE c.numero_id = ?").param(numB).query().listOfRows(),
				jdbc.sql("SELECT * FROM bloqueio_contato WHERE numero_id = ?").param(numB).query().listOfRows(),
				jdbc.sql("SELECT * FROM atendimento_config WHERE numero_id = ?").param(numB).query().listOfRows(),
				jdbc.sql("SELECT * FROM mensagem_enviada WHERE numero_id = ?").param(numB).query().listOfRows(),
				jdbc.sql("SELECT * FROM atendimento_envio_painel WHERE numero_id = ?").param(numB).query().listOfRows());
	}

	@Test
	void ca14_19_nenhuma_rota_de_a_devolve_texto_evento_pedido_custo_ou_contagem_de_b() {
		long mensagemDeA = jdbc.sql("SELECT id FROM mensagem WHERE conversa_id = ?").param(a).query(Long.class).single();
		var corpos = new StringBuilder();
		for (String rota : List.of("/conversas?numero_id=" + numA, "/conversas/" + a, "/conversas/" + a + "/mensagens",
				"/conversas/" + a + "/mensagens/" + mensagemDeA + "/imagem", "/numeros/" + numA + "/config", "/numeros/" + numA + "/custos",
				"/numeros/" + numA + "/bloqueios", "/aguardando?numero_id=" + numA)) {
			var r = get(rota);
			assertThat(r.status()).as(rota).isEqualTo(200);
			corpos.append(rota.contains("imagem") ? "" : r.corpo());
		}
		assertThat(corpos.toString()).doesNotContain("texto-so-de-B").doesNotContain("EVENTO-DE-B").doesNotContain("motivo-de-B")
				.doesNotContain("Cliente B").doesNotContain(GRUPO_B).doesNotContain("777");
		var custos = get("/numeros/" + numA + "/custos").json();
		assertThat(custos.get("hoje").asDouble()).isZero();
		assertThat(get("/numeros/resumo").json().get(0).get("aguardando").asInt()).isZero();
	}

	@Test
	void ca14_19_a_imagem_de_b_nao_abre_pela_conversa_de_a_e_vice_versa() {
		long mensagemDeB = jdbc.sql("SELECT id FROM mensagem WHERE conversa_id = ?").param(b).query(Long.class).single();
		assertThat(get("/conversas/" + a + "/mensagens/" + mensagemDeB + "/imagem").status()).isEqualTo(404);
		assertThat(get("/conversas/" + a2 + "/mensagens/" + mensagemDeB + "/imagem").status()).isEqualTo(404);
		assertThat(evo.chamadas("midia")).isEmpty();
	}

	@Test
	void ca14_19_bloquear_desbloquear_apagar_e_put_config_em_a_nao_mudam_nenhuma_linha_de_b() {
		var antes = linhasDeB();
		assertThat(post("/numeros/" + numA + "/bloqueios", "{\"jid\":\"" + CLI + "\"}").status()).isEqualTo(201);
		assertThat(delete("/numeros/" + numA + "/bloqueios/" + CLI_TEL).status()).isEqualTo(200);
		assertThat(put("/numeros/" + numA + "/config", "{\"agrupamento_s\":33,\"limite_diario_usd\":9.5}").status()).isEqualTo(200);
		assertThat(delete("/contatos/" + numA + "/" + CLI_TEL).status()).isEqualTo(200);
		assertThat(linhasDeB()).isEqualTo(antes);
		assertThat(conversaId(numB, CLI)).isEqualTo(b);
	}

	@Test
	void ca14_19_estado_de_a_nao_mexe_na_conversa_de_b_com_o_mesmo_jid() {
		var antes = linhasDeB();
		estadoPelo(a, "silenciada");
		assertThat(linhasDeB()).isEqualTo(antes);
	}

	@Test
	void ca14_19_o_envio_pela_conversa_de_b_sai_pela_instancia_atend_b_e_grava_so_na_de_b() {
		jdbc.sql("UPDATE atendimento_conversa SET estado = 'ia', aguardando_humano_desde = NULL WHERE conversa_id = ?").param(b).update();
		assertThat(enviarMensagem(b, CH1, "da B").status()).isEqualTo(201);
		assertThat(envios()).hasSize(1);
		assertThat(envios().getFirst().instancia()).isEqualTo("atend-b");
		assertThat(mensagensDe(numA, CLI).stream().map(m -> (String) m.get("papel"))).doesNotContain("atendente");
		assertThat(((Number) reserva(CH1).get("numero_id")).longValue()).isEqualTo(numB);
	}

	@Test
	void ca14_19_reserva_que_aponta_para_mensagem_de_outra_conversa_nao_marca_origem_envio() {
		long daB = jdbc.sql("SELECT id FROM mensagem WHERE conversa_id = ?").param(b).query(Long.class).single();
		reservar(CH1, a, numA, "x".repeat(64), "enviado", "2026-10-12T09:00:00");
		jdbc.sql("UPDATE atendimento_envio_painel SET mensagem_id = ? WHERE chave = ?").params(daB, CH1).update();
		var msgs = get("/conversas/" + b).json().get("mensagens");
		for (var m : msgs) {
			assertThat(m.get("origem_envio").isNull()).isTrue();
		}
	}

	@Test
	void ca14_19_resumo_e_aguardando_contam_por_numero_e_o_mesmo_jid_sao_duas_conversas() {
		var resumo = get("/numeros/resumo").json();
		for (var l : resumo) {
			long n = l.get("numero_id").asLong();
			assertThat(l.get("aguardando").asInt()).isEqualTo(n == numB ? 1 : 0);
		}
		assertThat(get("/aguardando?numero_id=" + numB).json().size()).isEqualTo(1);
		assertThat(get("/aguardando?numero_id=" + numA).json().size()).isZero();
		assertThat(Map.of("a", a, "b", b).get("a")).isNotEqualTo(b);
	}
}
