package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * CA12.6: a mensagem do atendente (estado.py:266-303 e :249-263): papel atendente com texto puro escapado, zera a espera,
 * ia vira humano com um evento só, silenciada continua, liga a resposta ao pedido sombra de até 30 min.
 */
@Timeout(180)
class AtendenteTest extends BaseDoAtendimento {

	private long conversaDoCliente() {
		clienteDiz("bom dia");
		esperarMensagens(numA, CLI, 1);
		return conversaId(numA, CLI);
	}

	// port: test_spec04_atendimento.py::test_ca04_5_fromme_sem_registro_e_atendente
	@Test
	void ca12_6_fromme_sem_registro_grava_atendente_com_texto_puro_e_vira_humano_com_o_evento_exato() {
		long c = conversaDoCliente();
		postar("atend-a", msg(CLI, "WA-AT1").deMim().texto("  Bom dia! Como posso ajudar?  ").push("Atendente Zé"));
		esperarMensagens(numA, CLI, 2);
		var ms = mensagensDe(numA, CLI);
		assertThat(papeis(numA, CLI)).containsExactly("user", "atendente");
		var at = ms.get(1);
		assertThat(at.get("conteudo")).as("texto puro, sem carimbo").isEqualTo("Bom dia! Como posso ajudar?");
		assertThat(at.get("wa_msg_id")).isEqualTo("WA-AT1");
		assertThat(at.get("autor_jid")).isEqualTo(A_JID);
		assertThat(at.get("autor_nome") == null || "".equals(at.get("autor_nome"))).isTrue();
		var linha = linhaDe(c);
		assertThat(linha.get("estado")).isEqualTo("humano");
		assertThat(linha.get("ultimo_humano_em")).isEqualTo("2026-10-12T10:00:00");
		var evs = eventos(c);
		assertThat(evs).hasSize(1);
		var ev = evs.getFirst();
		assertThat(ev.get("tipo")).isEqualTo("estado_alterado");
		assertThat(ev.get("de")).isEqualTo("ia");
		assertThat(ev.get("para")).isEqualTo("humano");
		assertThat(ev.get("origem")).isEqualTo("atendente_mensagem");
		assertThat(ev.get("dados_json")).as("formato do json.dumps").isEqualTo("{\"wa_msg_id\": \"WA-AT1\"}");
		assertThat(ev.get("criado_em")).isEqualTo("2026-10-12T10:00:00");
		assertThat(jdbc.sql("SELECT apelido FROM conversa WHERE id = ?").param(c).query(String.class).single())
			.as("o pushName do fromMe não vira apelido").isEqualTo("Fulano");
		assertThat(log.tem("INFO", "Atendimento: mensagem do atendente na conversa " + c + " (número atend-a)")).as(log.tudo()).isTrue();
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca12_6_o_dados_json_do_evento_leva_o_id_sem_escapar_unicode() {
		long c = conversaDoCliente();
		postar("atend-a", msg(CLI, "ÇÃO-é-1").deMim().texto("oi"));
		esperarMensagens(numA, CLI, 2);
		assertThat(eventos(c).getFirst().get("dados_json")).isEqualTo("{\"wa_msg_id\": \"ÇÃO-é-1\"}");
	}

	// port: test_spec04_atendimento.py::test_ca04_5_segunda_mensagem_do_atendente_nao_gera_outro_evento
	@Test
	void ca12_6_a_segunda_mensagem_do_atendente_nao_gera_outro_evento() {
		long c = conversaDoCliente();
		for (int i = 0; i < 4; i++) {
			atendenteDiz("resposta " + i);
			esperarMensagens(numA, CLI, 2 + i);
		}
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(eventos(c)).hasSize(1);
	}

	// port: test_spec04_atendimento.py::test_ca04_7_bloqueado_nasce_silenciada_e_atendente_nao_muda
	@Test
	void ca12_6_silenciada_continua_silenciada_mas_grava_o_ultimo_humano() {
		bloqueios.bloquear(numA, CLI, "colega");
		clienteDiz("oi colega");
		esperarMensagens(numA, CLI, 1);
		atendenteDiz("fala!");
		esperarMensagens(numA, CLI, 2);
		clienteDiz("de novo");
		esperarMensagens(numA, CLI, 3);
		long c = conversaId(numA, CLI);
		assertThat(estadoDe(numA, CLI)).isEqualTo("silenciada");
		assertThat(papeis(numA, CLI)).containsExactly("user", "atendente", "user");
		assertThat(eventos(c)).isEmpty();
		assertThat(linhaDe(c).get("ultimo_humano_em")).isNotNull();
	}

	// port: test_spec06_ia_respondendo.py::test_mensagem_do_atendente_limpa_aguardando_e_alertas
	@Test
	void ca12_6_zera_aguardando_humano_desde_e_alertas_enviados() {
		long c = conversaDoCliente();
		aguardando(c, "2026-10-12T09:30:00", "cancelamento", 2);
		atendenteDiz("Oi, sou a Ana, vou te ajudar");
		esperarMensagens(numA, CLI, 2);
		var linha = linhaDe(c);
		assertThat(linha.get("aguardando_humano_desde")).isNull();
		assertThat(num(linha.get("alertas_enviados"))).isZero();
		assertThat(linha.get("estado")).as("já era humano: continua").isEqualTo("humano");
		assertThat(eventos(c)).as("humano -> humano não gera evento").isEmpty();
	}

	// port: test_spec04_atendimento.py::test_ca04_5_atendente_inicia_contato
	@Test
	void ca12_6_o_atendente_inicia_o_contato_e_a_conversa_nasce_sem_apelido_em_humano() {
		postar("atend-a", msg(CLI).deMim().texto("Olá, aqui é da loja").push("Zé Atendente"));
		esperarMensagens(numA, CLI, 1);
		var c = jdbc.sql("SELECT * FROM conversa WHERE jid = ?").param(CLI).query().singleRow();
		assertThat(num(c.get("autorizada"))).isEqualTo(1);
		assertThat(c.get("destino_modulo")).isEqualTo("atendimento");
		assertThat(c.get("apelido")).isNull();
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(papeis(numA, CLI)).containsExactly("atendente");
		assertThat(eventos(num(c.get("id")))).hasSize(1);
		clienteDiz("oi!");
		esperarMensagens(numA, CLI, 2);
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(eventos(num(c.get("id")))).hasSize(1);
	}

	// port: test_spec04_atendimento.py::test_bloqueio_antes_de_existir_conversa_atendente_inicia
	@Test
	void ca12_6_bloqueio_antes_da_conversa_o_atendente_inicia_e_nasce_silenciada_sem_evento() {
		bloqueios.bloquear(numA, CLI, null);
		atendenteDiz("oi, é o colega");
		esperarMensagens(numA, CLI, 1);
		assertThat(estadoDe(numA, CLI)).isEqualTo("silenciada");
		assertThat(eventos(conversaId(numA, CLI))).isEmpty();
	}

	// port: test_spec04_atendimento.py::test_atendente_responde_antes_de_chegar_a_mensagem_do_cliente
	@Test
	void ca12_6_resposta_do_atendente_antes_da_pergunta_do_cliente() {
		postar("atend-a", msg(CLI, "R2").deMim().texto("resposta"));
		esperarMensagens(numA, CLI, 1);
		postar("atend-a", msg(CLI, "R1").texto("pergunta").push("Ana"));
		esperarMensagens(numA, CLI, 2);
		assertThat(mensagensDe(numA, CLI).stream().map(m -> m.get("papel") + ":" + m.get("wa_msg_id")).toList())
			.containsExactly("atendente:R2", "user:R1");
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(jdbc.sql("SELECT apelido FROM conversa WHERE jid = ?").param(CLI).query(String.class).single()).isEqualTo("Ana");
	}

	// --- ligação com o pedido sombra (estado.py:249-263) ---

	private String respostaDoPedido(String pedidoId) {
		Object v = jdbc.sql("SELECT resposta_atendente FROM atendimento_pedido WHERE pedido_id = ?").param(pedidoId).query()
			.singleRow().get("resposta_atendente");
		return v == null ? null : v.toString();
	}

	// port: test_spec06 / test_revisao_final (resposta_atendente do sombra)
	@Test
	void ca12_6_o_pedido_sombra_de_ate_30_min_sem_resposta_recebe_o_texto_so_a_primeira_conta() {
		long c = conversaDoCliente();
		semearPedido(c, "ped-1", "sombra", "2026-10-12T09:40:00", "2026-10-12T09:40:05", null, null);
		atendenteDiz("primeira resposta");
		esperarMensagens(numA, CLI, 2);
		assertThat(respostaDoPedido("ped-1")).isEqualTo("primeira resposta");
		assertThat(jdbc.sql("SELECT respondida_em FROM atendimento_pedido WHERE pedido_id = 'ped-1'").query(String.class).single())
			.isEqualTo("2026-10-12T10:00:00");
		relogio.avancar(java.time.Duration.ofMinutes(1));
		atendenteDiz("segunda resposta");
		esperarMensagens(numA, CLI, 3);
		assertThat(respostaDoPedido("ped-1")).as("só a primeira conta").isEqualTo("primeira resposta");
	}

	@Test
	void ca12_6_aos_30_min_exatos_liga_e_aos_31_nada() {
		long c = conversaDoCliente();
		semearPedido(c, "ped-30", "sombra", "2026-10-12T09:30:00", null, null, null);
		atendenteDiz("liga");
		esperarMensagens(numA, CLI, 2);
		assertThat(respostaDoPedido("ped-30")).isEqualTo("liga");
		long c2 = semearConversa(numA, CLI2, "Outro", "ia");
		semearPedido(c2, "ped-31", "sombra", "2026-10-12T09:29:00", null, null, null);
		postar("atend-a", msg(CLI2).deMim().texto("não liga"));
		esperarMensagens(numA, CLI2, 1);
		assertThat(respostaDoPedido("ped-31")).isNull();
	}

	@Test
	void ca12_6_so_o_mais_recente_so_do_modo_sombra_e_so_da_mesma_conversa() {
		long c = conversaDoCliente();
		long outra = semearConversa(numA, CLI2, "Outro", "ia");
		semearPedido(c, "ped-antigo", "sombra", "2026-10-12T09:45:00", "2026-10-12T09:45:05", null, null);
		semearPedido(c, "ped-recente-real", "real", "2026-10-12T09:50:00", null, null, null);
		semearPedido(outra, "ped-da-outra", "sombra", "2026-10-12T09:55:00", null, null, null);
		atendenteDiz("resposta");
		esperarMensagens(numA, CLI, 2);
		assertThat(respostaDoPedido("ped-antigo")).as("o mais recente SOMBRA da conversa").isEqualTo("resposta");
		assertThat(respostaDoPedido("ped-recente-real")).isNull();
		assertThat(respostaDoPedido("ped-da-outra")).as("isolamento por conversa_id").isNull();
	}

	@Test
	void ca12_6_o_pedido_mais_recente_que_ja_tem_resposta_nao_passa_para_o_anterior() {
		long c = conversaDoCliente();
		semearPedido(c, "ped-a", "sombra", "2026-10-12T09:45:00", "2026-10-12T09:45:05", null, null);
		semearPedido(c, "ped-b", "sombra", "2026-10-12T09:50:00", null, "já respondido", null);
		atendenteDiz("nova");
		esperarMensagens(numA, CLI, 2);
		assertThat(respostaDoPedido("ped-a")).isNull();
		assertThat(respostaDoPedido("ped-b")).isEqualTo("já respondido");
	}

	@Test
	void ca12_6_a_resposta_ligada_e_o_texto_como_gravado_com_o_marcador_da_midia() {
		long c = conversaDoCliente();
		semearPedido(c, "ped-m", "sombra", "2026-10-12T09:55:00", null, null, null);
		postar("atend-a", msg(CLI).deMim().cru(java.util.Map.of("videoMessage", java.util.Map.of("caption", "veja")), "videoMessage"));
		esperarMensagens(numA, CLI, 2);
		assertThat(respostaDoPedido("ped-m")).isEqualTo("[mídia] veja");
	}

	// port: test_spec04_atendimento.py::test_atendente_responde_pelo_whatsapp_web_e_desktop
	@Test
	void ca12_6_o_conteudo_da_mensagem_do_atendente_nunca_vai_para_o_log() {
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		atendenteDiz("CONTEUDO-DO-ATENDENTE-SECRETO");
		esperarMensagens(numA, CLI, 2);
		assertThat(log.tudo()).doesNotContain("CONTEUDO-DO-ATENDENTE-SECRETO");
	}
}
