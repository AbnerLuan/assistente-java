package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAP.17 (spec P, P3, D9): {@code GET /api/cliente/uso}. As respostas da IA do mês do próprio cliente contra a franquia, e a situação pelos avisos de limite da F3b; o corpo nunca
 * traz valor em dólar nem o valor do limite; o mês segue o fuso do Clock. Sem rede, dados sintéticos.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class UsoDoClienteTest extends BaseDoPainelDoCliente {

	private static final String ROTA = "/api/cliente/uso";

	private String tokenDeB;

	@BeforeEach
	void semear() {
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", Map.of("atendimento_indicadores", "ver"));
		criarCliente(3, "Clinica Sintetica C", "ativo");
		numeroDoCliente(2, 200, "atend-c2-1", "conectado");
		conversa(2, 20, 200);
	}

	private static void conversa(long cliente, long conversaId, long numeroId) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (" + conversaId + ", " + numeroId + ", '5500000000" + conversaId
						+ "@s.whatsapp.net', 'Contato " + conversaId + "', 'individual', '2026-10-01T08:00:00')");
	}

	/** {@code n} respostas da IA (mensagem assistant + envio gravado) em {@code quando}, com ids próprios do lote. */
	private static void respostas(long cliente, long conversaId, long numeroId, String lote, int n, String quando) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em, wa_msg_id) SELECT " + conversaId + ", 'j', 'assistant', 'ola', '" + quando
						+ "', '"
						+ lote + "-' || g FROM generate_series(1, " + n + ") g",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) SELECT " + numeroId + ", '" + lote + "-' || g, " + conversaId
						+ ", '"
						+ quando + "' FROM generate_series(1, " + n + ") g");
	}

	private static void aviso(long cliente, String tipo, String periodo, int limiar) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO aviso_de_limite (tipo, periodo, limiar, valor, limite, criado_em) VALUES ('" + tipo + "', '" + periodo + "', " + limiar
						+ ", 12.3456, 15.0000, now())");
	}

	@Test
	void cap17_cento_e_vinte_respostas_sem_aviso_dao_normal_e_a_franquia_padrao() {
		respostas(2, 20, 200, "a", 120, "2026-10-10T10:00:00");
		var corpo = corpo(obterFora(ROTA, tokenDeB));
		assertThat(corpo.get("mes").asString()).isEqualTo("2026-10");
		assertThat(corpo.get("respostas_da_ia").asInt()).isEqualTo(120);
		assertThat(corpo.get("franquia").asInt()).isEqualTo(3000);
		assertThat(corpo.get("situacao").asString()).isEqualTo("normal");
	}

	@Test
	void cap17_sem_nenhuma_resposta_o_uso_e_zero() {
		var corpo = corpo(obterFora(ROTA, tokenDeB));
		assertThat(corpo.get("respostas_da_ia").asInt()).isZero();
		assertThat(corpo.get("situacao").asString()).isEqualTo("normal");
	}

	@Test
	void cap17_aviso_a_80_por_cento_e_alto_e_a_100_e_no_limite() {
		respostas(2, 20, 200, "a", 5, "2026-10-10T10:00:00");
		aviso(2, "custo_ia_mes", "2026-10", 80);
		assertThat(corpo(obterFora(ROTA, tokenDeB)).get("situacao").asString()).isEqualTo("alto");
		aviso(2, "custo_ia_mes", "2026-10", 100);
		assertThat(corpo(obterFora(ROTA, tokenDeB)).get("situacao").asString()).isEqualTo("no_limite");
	}

	@Test
	void cap17_so_conta_o_aviso_de_custo_do_mes_do_proprio_cliente() {
		respostas(2, 20, 200, "a", 3, "2026-10-10T10:00:00");
		aviso(2, "custo_ia_mes", "2026-09", 100);
		aviso(2, "mensagens_por_hora", "2026-10-15T14", 100);
		aviso(2, "envio_em_massa_dia", "2026-10-15", 100);
		numeroDoCliente(3, 300, "atend-c3-1", "conectado");
		aviso(3, "custo_ia_mes", "2026-10", 100);
		aviso(1, "custo_ia_mes", "2026-10", 100);
		assertThat(corpo(obterFora(ROTA, tokenDeB)).get("situacao").asString()).as("nenhum aviso é deste mês, deste tipo e deste cliente").isEqualTo("normal");
	}

	@Test
	void cap17_o_corpo_nunca_traz_dolar_nem_o_valor_do_limite() {
		respostas(2, 20, 200, "a", 4, "2026-10-10T10:00:00");
		aviso(2, "custo_ia_mes", "2026-10", 100);
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO limite_do_cliente (custo_ia_mes_usd, mensagens_por_hora) VALUES (15.0000, 60)");
		var r = obterFora(ROTA, tokenDeB);
		var corpo = corpo(r);
		var chaves = new ArrayList<String>();
		corpo.propertyNames().forEach(chaves::add);
		assertThat(chaves).containsExactly("mes", "respostas_da_ia", "franquia", "situacao");
		String bruto = texto(r);
		assertThat(bruto).doesNotContain("12.3456", "15.0", "usd", "custo", "dolar", "\"limite\"", "por_hora");
	}

	@Test
	void cap17_so_conta_a_ia_neste_mes_e_neste_cliente() {
		respostas(2, 20, 200, "a", 7, "2026-10-01T00:00:00");
		respostas(2, 20, 200, "b", 2, "2026-09-30T23:59:59");
		respostas(2, 20, 200, "c", 4, "2026-11-01T00:00:00");
		// do papel atendente (a equipe da clínica), mesmo envio gravado: não é a IA
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em, wa_msg_id) VALUES (20, 'j', 'atendente', 'oi', '2026-10-12T10:00:00', 'h-1')",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (200, 'h-1', 20, '2026-10-12T10:00:00')");
		// de outro cliente
		numeroDoCliente(3, 300, "atend-c3-1", "conectado");
		conversa(3, 30, 300);
		respostas(3, 30, 300, "d", 50, "2026-10-10T10:00:00");
		assertThat(corpo(obterFora(ROTA, tokenDeB)).get("respostas_da_ia").asInt()).isEqualTo(7);
		String deC = usuarioDoCliente(3, 390, "carla.c", Map.of());
		assertThat(corpo(obterFora(ROTA, deC)).get("respostas_da_ia").asInt()).isEqualTo(50);
	}

	@Test
	void cap17_o_mes_segue_o_fuso_do_clock() {
		respostas(2, 20, 200, "a", 3, "2026-10-31T23:00:00");
		respostas(2, 20, 200, "b", 5, "2026-11-01T00:30:00");
		relogio.definir(LocalDateTime.of(2026, 10, 31, 23, 45, 0));
		var outubro = corpo(obterFora(ROTA, tokenDoUsuario(USUARIO_DE_B)));
		assertThat(outubro.get("mes").asString()).isEqualTo("2026-10");
		assertThat(outubro.get("respostas_da_ia").asInt()).isEqualTo(3);
		relogio.definir(LocalDateTime.of(2026, 11, 1, 0, 10, 0));
		var novembro = corpo(obterFora(ROTA, tokenDoUsuario(USUARIO_DE_B)));
		assertThat(novembro.get("mes").asString()).isEqualTo("2026-11");
		assertThat(novembro.get("respostas_da_ia").asInt()).isEqualTo(5);
	}

	@Test
	void d9_qualquer_usuario_do_cliente_le_o_uso_mesmo_sem_nenhuma_funcao() {
		String semFuncao = usuarioDoCliente(2, 291, "sem.funcao", Map.of());
		assertThat(status(obterFora(ROTA, semFuncao))).isEqualTo(200);
		assertThat(status(obterFora(ROTA, null))).isEqualTo(401);
	}

	@Test
	void d3_o_cliente_da_instalacao_recebe_404_antes_de_qualquer_permissao() {
		String deA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", Map.of("atendimento_indicadores", "ver"));
		assertThat(status(obterFora(ROTA, deA))).isEqualTo(404);
		String deAsemFuncao = usuarioDoCliente(1, 191, "ana2.a", Map.of());
		assertThat(status(obterFora(ROTA, deAsemFuncao))).isEqualTo(404);
	}
}
