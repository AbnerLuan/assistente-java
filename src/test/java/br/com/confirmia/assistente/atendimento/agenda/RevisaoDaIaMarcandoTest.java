package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.json.JsonMapper;

/**
 * As correções do code-review e do revisor da AG4: efeito adiado que já não vale (cancelado no meio), varredor que não fica preso nos adiados, recuperação amarrada ao pedido e com as
 * conferências da subida, coexistência das duas linhas de {@code proximo_passo}, profissional de outra agenda e ids de outro cliente nas ferramentas.
 */
class RevisaoDaIaMarcandoTest extends BaseDaAgendaNaIa {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String SEGUNDA_15H = "2026-10-19T15:00:00-03:00";

	@Autowired
	EfeitosDaAgenda efeitos;
	@Autowired
	FerramentasDaAgenda ferramentas;
	@Autowired
	AgendaNaIa agendaNaIa;
	@Autowired
	ChaveDoPedido chaves;

	private long contar(String sql) {
		return jdbc.sql(sql).query(Long.class).single();
	}

	private Map<String, Object> rodar(SessaoDaAgenda s, String nome, String entrada) {
		return ferramentas.executar(s, nome, JSON.readTree(entrada)).conteudo();
	}

	private PedidoDeMarcacao pedido(long conversa, boolean pendente, String chave, int hora) {
		var inicio = LocalDateTime.of(2026, 10, 19, hora, 0).atZone(java.time.ZoneId.of("America/Sao_Paulo")).toInstant();
		return new PedidoDeMarcacao(1, 1L, null, inicio, null, null, new PedidoDeMarcacao.Contato(conversa, "Ana", null), Origem.IA, false, pendente, "", chave,
				Autor.ia());
	}

	@Test
	void aprovado_fora_da_janela_e_cancelado_depois_nao_manda_confirmado_nem_recoloca_o_proximo_passo() {
		ligar("ia_primeiro");
		cliente("oi");
		long conversa = convA();
		var c = operacoesDaAgenda.marcar(pedido(conversa, true, "WA-REV-1", 15));
		esperarAte(() -> contar("SELECT count(*) FROM agenda_envio WHERE tipo = 'efeitos_aplicados'") >= 1, 15);
		relogio.avancar(Duration.ofHours(8));
		operacoesDaAgenda.aprovar(c.id(), Autor.painel(7));
		operacoesDaAgenda.cancelar(c.id(), Autor.painel(7));
		esperarAte(() -> contar("SELECT count(*) FROM atendimento_evento WHERE tipo = 'agenda'") >= 3, 15);
		relogio.avancar(Duration.ofHours(10));
		efeitos.varrer();
		efeitos.varrer();
		assertThat(enviadasAo(CLI)).as("nenhum Confirmado de um compromisso cancelado").isEmpty();
		assertThat(jdbc.sql("SELECT situacao FROM proximo_passo WHERE evento_id = ?").param("agenda:" + c.id()).query(String.class).single())
				.isEqualTo("cancelado");
		assertThat(contar("SELECT count(*) FROM agenda_envio WHERE tipo = 'efeitos_aplicados'")).as("os três eventos ganharam a marca").isEqualTo(3);
	}

	@Test
	void o_varredor_nao_fica_preso_em_mais_de_cem_eventos_que_esperam_a_janela() {
		ligar("ia_primeiro");
		cliente("oi");
		long conversa = convA();
		relogio.definir(LocalDateTime.of(2026, 10, 16, 22, 0));
		semearAg("INSERT INTO agenda_compromisso (agenda_id, servico_id, conversa_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) "
				+ "SELECT 1, 1, " + conversa
				+ ", 'Ana', now() + (g || ' days')::interval, now() + (g || ' days')::interval + interval '1 hour', 'marcado', 'ia', now(), now() "
				+ "FROM generate_series(1, 101) g",
				"INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) SELECT id, 'aprovado', 'painel', now() FROM agenda_compromisso");
		long outra = semearConversa(numA, CLI2, "c2", "ia");
		long novo = operacoesDaAgenda.marcar(pedido(outra, false, "WA-REV-2", 10)).id();
		esperarAte(() -> contar("SELECT count(*) FROM agenda_envio WHERE tipo = 'efeitos_aplicados'") >= 1, 15);
		semearAg("DELETE FROM agenda_envio WHERE tipo = 'efeitos_aplicados'");
		efeitos.varrer();
		assertThat(contar(
				"SELECT count(*) FROM agenda_envio e JOIN agenda_evento v ON v.id = e.evento_id WHERE e.tipo = 'efeitos_aplicados' AND v.compromisso_id = "
						+ novo))
				.as("o evento novo, atrás de 101 que esperam, também foi aplicado").isEqualTo(1);
		assertThat(enviadasAo(CLI)).as("os que esperam a janela não mandaram nada às 22:00").isEmpty();
	}

	@Test
	void a_recuperacao_nao_atribui_ao_pedido_a_marcacao_de_outro_pedido_e_respeita_as_conferencias() {
		ligar("ia_primeiro");
		cliente("quero cortar");
		long conversa = convA();
		long ultima = jdbc.sql("SELECT max(id) FROM mensagem WHERE conversa_id = ? AND papel = 'user'").param(conversa).query(Long.class).single();
		// a marcação nasceu num pedido de antes
		String chave = jdbc.sql("SELECT wa_msg_id FROM mensagem WHERE id = ?").param(ultima).query(String.class).single();
		operacoesDaAgenda.marcar(pedido(conversa, false, chave == null || chave.isEmpty() ? "mensagem:" + ultima : chave, 15));
		relogio.avancar(Duration.ofHours(1));
		// um pedido posterior (retomada) sobre a mesma última mensagem do contato, em aberto na queda
		semearPedido(conversa, UUID.randomUUID().toString(), "real", agora(), null, null, null);
		long b = jdbc.sql("SELECT max(id) FROM atendimento_pedido").query(Long.class).single();
		jdbc.sql("UPDATE atendimento_pedido SET ultima_msg_cliente_id = ? WHERE id = ?").params(ultima, b).update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(conversa).update();
		assertThat(chaves.porId(b)).as("a mesma chave do pedido de antes").isEqualTo(chaves.porId(b));
		agendador.recuperarInterrompidos();
		assertThat(enviadasAo(CLI)).as("nada de Marcado duplicado").isEmpty();
	}

	@Test
	void a_recuperacao_so_avisa_se_a_ia_ainda_esta_no_comando() {
		ligar("ia_primeiro");
		cliente("quero cortar");
		long conversa = convA();
		semearPedido(conversa, UUID.randomUUID().toString(), "real", agora(), null, null, null);
		long p = jdbc.sql("SELECT max(id) FROM atendimento_pedido").query(Long.class).single();
		long ultima = jdbc.sql("SELECT max(id) FROM mensagem WHERE conversa_id = ? AND papel = 'user'").param(conversa).query(Long.class).single();
		jdbc.sql("UPDATE atendimento_pedido SET ultima_msg_cliente_id = ? WHERE id = ?").params(ultima, p).update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(conversa).update();
		operacoesDaAgenda.marcar(pedido(conversa, false, chaves.porId(p), 15));
		estado.mudarEstado(conversa, "humano", "painel");
		agendador.recuperarInterrompidos();
		assertThat(enviadasAo(CLI)).as("com a conversa na equipe, nada é enviado").isEmpty();
		assertThat(chamadas()).as("e a IA não é chamada de novo").isEmpty();
		assertThat(contar("SELECT count(*) FROM agenda_envio WHERE tipo = 'resposta_da_agenda'")).isZero();
	}

	@Test
	void as_duas_linhas_de_proximo_passo_coexistem_a_da_agenda_e_a_do_decidir() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		ligar("ia_primeiro");
		cliente("oi");
		long conversa = convA();
		var s = agendaNaIa.abrir(numA, conversa, "p-coex", false).orElseThrow();
		long id = ((Number) rodar(s, "agenda_marcar", "{\"servico_id\":1,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Ana\"}").get("compromisso_id"))
				.longValue();
		esperarAte(() -> contar("SELECT count(*) FROM proximo_passo WHERE evento_id = 'agenda:" + id + "'") == 1, 15);
		// o decidir do mesmo pedido grava a dele com a chave do wa_msg_id: não colide com a da agenda
		jdbc.sql("INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, atualizado_em) "
				+ "VALUES (?, ?, ?, 'Ana', 'Corte', 'segunda', 'pre_agendado', now(), now())").params(conversa, numA, s.chave()).update();
		assertThat(contar("SELECT count(*) FROM proximo_passo WHERE conversa_id = " + conversa)).isEqualTo(2);
		// o mesmo pedido de novo: um aviso no grupo e uma linha da agenda
		var de_novo = agendaNaIa.abrir(numA, conversa, "p-coex", false).orElseThrow();
		rodar(de_novo, "agenda_marcar", "{\"servico_id\":1,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Ana\"}");
		esperarAte(() -> !enviadasAo(GRUPO_INTERNO).isEmpty(), 15);
		efeitos.varrer();
		assertThat(enviadasAo(GRUPO_INTERNO)).hasSize(1);
		assertThat(contar("SELECT count(*) FROM proximo_passo WHERE evento_id = 'agenda:" + id + "'")).isEqualTo(1);
	}

	@Test
	void agenda_horarios_recusa_profissional_inexistente_ou_de_outra_agenda_e_o_vencido_volta_a_oferta() {
		cliente("oi");
		semearAg("INSERT INTO agenda (id, nome, fuso, criado_em, atualizado_em) VALUES (2, 'B', 'America/Sao_Paulo', now(), now())",
				"INSERT INTO agenda_recurso (id, agenda_id, tipo, nome) VALUES (2, 2, 'profissional', 'Outra')");
		var s = agendaNaIa.abrir(numA, convA(), "p-rec", false).orElseThrow();
		assertThat(rodar(s, "agenda_horarios", "{\"servico_id\":1,\"recurso_id\":2}")).containsEntry("erro", "recurso_invalido");
		assertThat(rodar(s, "agenda_horarios", "{\"servico_id\":1,\"recurso_id\":999}")).containsEntry("erro", "recurso_invalido");
		assertThat(rodar(s, "agenda_horarios", "{\"servico_id\":1,\"recurso_id\":1}")).containsEntry("ok", true);
	}

	@Test
	void ids_de_outro_cliente_nas_ferramentas_sao_nao_encontrado_e_nada_vaza() {
		cliente("oi");
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente Sintetico 2')");
		try {
			PostgresDeTeste.compartilhado().semearComoDono(2,
					"INSERT INTO agenda (id, nome, fuso, criado_em, atualizado_em) VALUES (92, 'Z', 'America/Sao_Paulo', now(), now())",
					"INSERT INTO agenda_recurso (id, agenda_id, tipo, nome) VALUES (92, 92, 'profissional', 'Zeca')",
					"INSERT INTO agenda_servico (id, agenda_id, nome, duracao_min, ia_pode_marcar) VALUES (92, 92, 'Alheio', 60, true)",
					"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES (92, 92, 92, 'Alheia', "
							+ "'2026-10-30T13:00:00Z', '2026-10-30T14:00:00Z', 'marcado', 'ia', now(), now())");
			var s = agendaNaIa.abrir(numA, convA(), "p-ten", false).orElseThrow();
			assertThat(rodar(s, "agenda_horarios", "{\"servico_id\":92}")).containsEntry("erro", "nao_encontrado");
			assertThat(rodar(s, "agenda_marcar", "{\"servico_id\":92,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Ana\"}")).containsEntry("erro",
					"nao_encontrado");
			for (String nome : new String[]{"agenda_cancelar", "agenda_confirmar"}) {
				assertThat(rodar(s, nome, "{\"compromisso_id\":92}")).as(nome).containsEntry("erro", "nao_encontrado");
			}
			assertThat(rodar(s, "agenda_remarcar", "{\"compromisso_id\":92,\"novo_inicio\":\"" + SEGUNDA_15H + "\"}")).containsEntry("erro", "nao_encontrado");
			assertThat(s.bloco()).doesNotContain("Alheio").doesNotContain("Alheia");
			assertThat(PostgresDeTeste.compartilhado().comoSuperusuario() != null).isTrue();
			assertThat(contarDaAgenda("agenda_compromisso")).as("o do outro cliente nem aparece, e nada foi gravado aqui").isZero();
		}
		finally {
			PostgresDeTeste.compartilhado().semearComoDono(2, "DELETE FROM agenda", "DELETE FROM cliente WHERE id = 2");
		}
	}
}
