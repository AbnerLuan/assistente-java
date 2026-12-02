package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.custos.ReservaDeUso;
import br.com.confirmia.assistente.custos.TabelaDePrecos;
import br.com.confirmia.assistente.ia.ClienteAnthropic;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * CAG2.6 e CAG2.14 (spec AG2) no atendimento: a escolha da base, o pedido ao modelo (ferramenta forçada), a limpeza dos nomes, o custo em {@code uso} e o limite de 5 por hora com a vaga
 * reservada de forma atômica antes da chamada (10 pedidos simultâneos, no máximo 5 chamadas) e contando também a tentativa que falha ou estoura o prazo. Modelo mockado, banco real.
 */
class SugestaoDeServicosDaBaseTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String BASE = "## Serviços e preços\nLimpeza de pele R$ 120\nDesign de sobrancelha R$ 50\n\n## Perguntas frequentes\nAceita cartão? Sim.";

	private javax.sql.DataSource fonte;
	private JdbcClient jdbc;
	private ReservaDeUso uso;
	private ClienteAnthropic modelo;
	private SugestaoDeServicosDaBase sugestao;
	private final AtomicInteger chamadas = new AtomicInteger();
	private final java.util.concurrent.atomic.AtomicReference<Instant> agora = new java.util.concurrent.atomic.AtomicReference<>(
			Instant.parse("2026-12-01T13:00:00Z"));

	@BeforeEach
	void montar() throws Exception {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (7, 'inst-sug-7', 'n7', now())",
				"INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (8, 'inst-sug-8', 'n8', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em, ia_base) VALUES (7, 'ia_primeiro', '{}', 'America/Sao_Paulo', now(), 'só texto solto')",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em, ia_base) VALUES (8, 'ia_primeiro', '{}', 'America/Sao_Paulo', now(), '"
						+ BASE.replace("'", "''") + "')",
				"INSERT INTO agenda (id, nome, fuso, criado_em, atualizado_em) VALUES (1, 'Agenda', 'America/Sao_Paulo', now(), now())",
				"INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (7, 1)", "INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (8, 1)");
		fonte = banco.comoAppDoCliente(1);
		jdbc = JdbcClient.create(fonte);
		var transacao = new TransactionTemplate(new DataSourceTransactionManager(fonte));
		uso = new ReservaDeUso(jdbc, relogio(), new TabelaDePrecos(), transacao);
		modelo = mock(ClienteAnthropic.class);
		responder("Limpeza de pele", " Design de sobrancelha ", "limpeza de PELE", "Massagem", "x".repeat(81), "");
		sugestao = nova(Duration.ofSeconds(20), uso);
	}

	private Clock relogio() {
		return new Clock() {
			@Override
			public ZoneId getZone() {
				return ZoneId.of("America/Sao_Paulo");
			}

			@Override
			public Clock withZone(ZoneId zona) {
				return this;
			}

			@Override
			public Instant instant() {
				return agora.get();
			}
		};
	}

	private SugestaoDeServicosDaBase nova(Duration prazo, ReservaDeUso registro) {
		return new SugestaoDeServicosDaBase(mock(PortaoDaAgenda.class), jdbc, modelo, registro, "claude-haiku-4-5", prazo);
	}

	private void responder(String... nomes) throws IOException {
		var resposta = JSON.createObjectNode();
		resposta.putObject("usage").put("input_tokens", 100).put("output_tokens", 20);
		var bloco = resposta.putArray("content").addObject();
		bloco.put("type", "tool_use").put("name", "sugerir_servicos");
		var lista = bloco.putObject("input").putArray("nomes");
		for (String n : nomes) {
			lista.add(n);
		}
		when(modelo.criar(any(JsonNode.class), any(ClienteAnthropic.Cancelavel.class))).thenAnswer(i -> {
			chamadas.incrementAndGet();
			return resposta;
		});
	}

	private long usos() {
		return jdbc.sql("SELECT count(*) FROM uso WHERE tipo = 'agenda_sugestao'").query(Long.class).single();
	}

	@Test
	void cag2_6_sugere_limpo_nao_grava_servico_e_registra_o_custo_sem_conversa() {
		var r = sugestao.sugerir();
		assertThat(r.motivo()).isNull();
		assertThat(r.nomes()).containsExactly("Limpeza de pele", "Design de sobrancelha", "Massagem");
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_servico").query(Long.class).single()).isZero();
		var linha = jdbc.sql("SELECT conversa_id, jid, modelo, tokens_entrada, tokens_saida FROM uso WHERE tipo = 'agenda_sugestao'").query().singleRow();
		assertThat(linha.get("conversa_id")).isNull();
		assertThat(linha.get("jid")).isEqualTo("-");
		assertThat(linha.get("modelo")).isEqualTo("claude-haiku-4-5");
		assertThat(((Number) linha.get("tokens_entrada")).longValue()).isEqualTo(100);
		assertThat(((Number) linha.get("tokens_saida")).longValue()).isEqualTo(20);
	}

	@Test
	void cag2_6_o_pedido_leva_a_ferramenta_forcada_a_secao_escapada_e_so_a_base_do_numero_de_menor_id_com_a_secao() throws Exception {
		var capturado = org.mockito.ArgumentCaptor.forClass(JsonNode.class);
		sugestao.sugerir();
		verify(modelo).criar(capturado.capture(), any(ClienteAnthropic.Cancelavel.class));
		JsonNode corpo = capturado.getValue();
		assertThat(corpo.get("model").asString()).isEqualTo("claude-haiku-4-5");
		assertThat(corpo.get("max_tokens").asInt()).isEqualTo(400);
		assertThat(corpo.get("tool_choice").get("name").asString()).isEqualTo("sugerir_servicos");
		String conteudo = corpo.get("messages").get(0).get("content").asString();
		assertThat(conteudo).startsWith("<servicos>").contains("Limpeza de pele R$ 120").doesNotContain("Aceita cartão");
	}

	@Test
	void cag2_6_sem_a_secao_nao_chama_o_modelo_nem_grava_uso() {
		jdbc.sql("UPDATE atendimento_config SET ia_base = 'nada de serviços' WHERE numero_id = 8").update();
		var r = sugestao.sugerir();
		assertThat(r.nomes()).isEmpty();
		assertThat(r.motivo()).isEqualTo("sem_servicos_na_base");
		assertThat(chamadas.get()).isZero();
		assertThat(usos()).isZero();
	}

	@Test
	void cag2_14_dez_pedidos_simultaneos_com_o_limite_em_cinco_chamam_o_modelo_no_maximo_cinco_vezes() throws Exception {
		var pool = Executors.newFixedThreadPool(10);
		var largada = new CountDownLatch(1);
		var futuros = new ArrayList<Future<String>>();
		for (int i = 0; i < 10; i++) {
			futuros.add(pool.submit(() -> {
				largada.await();
				try {
					sugestao.sugerir();
					return "ok";
				}
				catch (ErroDaAgenda e) {
					return e.codigo();
				}
			}));
		}
		largada.countDown();
		List<String> resultados = new ArrayList<>();
		for (var f : futuros) {
			resultados.add(f.get());
		}
		pool.shutdown();
		assertThat(resultados.stream().filter("ok"::equals).count()).isEqualTo(5);
		assertThat(resultados.stream().filter("sugestao_limite"::equals).count()).isEqualTo(5);
		assertThat(chamadas.get()).isEqualTo(5);
		assertThat(usos()).isEqualTo(5);
	}

	@Test
	void cag2_14_falha_e_prazo_do_modelo_contam_para_o_limite_e_a_reserva_fica_sem_tokens() throws Exception {
		var falha = nova(Duration.ofSeconds(20), uso);
		when(modelo.criar(any(JsonNode.class), any(ClienteAnthropic.Cancelavel.class))).thenAnswer(i -> {
			chamadas.incrementAndGet();
			throw new IOException("conexão caiu");
		});
		for (int i = 0; i < 3; i++) {
			assertThat(org.assertj.core.api.Assertions.catchThrowableOfType(ErroDaAgenda.class, falha::sugerir).codigo()).isEqualTo("sugestao_indisponivel");
		}
		var lento = nova(Duration.ofMillis(150), uso);
		when(modelo.criar(any(JsonNode.class), any(ClienteAnthropic.Cancelavel.class))).thenAnswer(i -> {
			chamadas.incrementAndGet();
			Thread.sleep(3000);
			return JSON.createObjectNode();
		});
		for (int i = 0; i < 2; i++) {
			assertThat(org.assertj.core.api.Assertions.catchThrowableOfType(ErroDaAgenda.class, lento::sugerir).codigo()).isEqualTo("sugestao_indisponivel");
		}
		assertThat(usos()).as("as cinco tentativas contam").isEqualTo(5);
		assertThat(jdbc.sql("SELECT coalesce(sum(tokens_entrada + tokens_saida), 0) FROM uso WHERE tipo = 'agenda_sugestao'").query(Long.class).single())
				.isZero();
		assertThat(jdbc.sql("SELECT coalesce(sum(custo_usd), 0) FROM uso WHERE tipo = 'agenda_sugestao'").query(Double.class).single()).isZero();
		int antes = chamadas.get();
		var sexta = org.assertj.core.api.Assertions.catchThrowableOfType(ErroDaAgenda.class, falha::sugerir);
		assertThat(sexta.codigo()).isEqualTo("sugestao_limite");
		assertThat(chamadas.get()).as("a sexta não chega ao modelo").isEqualTo(antes);
	}

	@Test
	void cag2_14_sem_conseguir_reservar_a_vaga_recusa_sem_chamar_o_modelo() throws Exception {
		var quebrado = spy(uso);
		doThrow(new IllegalStateException("banco fora")).when(quebrado).reservar(any(), any(), org.mockito.ArgumentMatchers.anyInt());
		var recusada = nova(Duration.ofSeconds(20), quebrado);
		assertThat(org.assertj.core.api.Assertions.catchThrowableOfType(ErroDaAgenda.class, recusada::sugerir).codigo()).isEqualTo("sugestao_indisponivel");
		assertThat(chamadas.get()).isZero();
		verify(modelo, never()).criar(any(JsonNode.class), any(ClienteAnthropic.Cancelavel.class));
	}

	@Test
	void cag2_14_na_borda_da_janela_de_uma_hora_59_59_ainda_conta_e_60_00_libera() {
		for (int i = 0; i < 5; i++) {
			sugestao.sugerir();
		}
		Instant inicio = agora.get();
		agora.set(inicio.plusSeconds(3599));
		assertThat(org.assertj.core.api.Assertions.catchThrowableOfType(ErroDaAgenda.class, sugestao::sugerir).codigo()).as("59:59 ainda conta")
				.isEqualTo("sugestao_limite");
		assertThat(chamadas.get()).isEqualTo(5);
		agora.set(inicio.plusSeconds(3600));
		assertThat(sugestao.sugerir().motivo()).as("60:00 libera").isNull();
		assertThat(chamadas.get()).isEqualTo(6);
	}

	@Test
	void cag2_14_nenhum_log_leva_o_texto_da_base_nem_a_resposta_do_modelo() throws Exception {
		var anexo = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
		anexo.start();
		var raiz = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
		var nivelAntes = raiz.getLevel();
		raiz.setLevel(ch.qos.logback.classic.Level.ALL);
		raiz.addAppender(anexo);
		try {
			sugestao.sugerir();
			when(modelo.criar(any(JsonNode.class), any(ClienteAnthropic.Cancelavel.class))).thenThrow(new IOException("Limpeza de pele R$ 120 Massagem"));
			assertThat(org.assertj.core.api.Assertions.catchThrowableOfType(ErroDaAgenda.class, sugestao::sugerir).codigo()).isEqualTo("sugestao_indisponivel");
			var lento = nova(Duration.ofMillis(100), uso);
			when(modelo.criar(any(JsonNode.class), any(ClienteAnthropic.Cancelavel.class))).thenAnswer(i -> {
				Thread.sleep(2000);
				return JSON.createObjectNode();
			});
			assertThat(org.assertj.core.api.Assertions.catchThrowableOfType(ErroDaAgenda.class, lento::sugerir).codigo()).isEqualTo("sugestao_indisponivel");
		}
		finally {
			raiz.detachAppender(anexo);
			raiz.setLevel(nivelAntes);
		}
		assertThat(anexo.list).as("o teste enxerga o log da sugestão").isNotEmpty();
		for (var evento : anexo.list) {
			String tudo = evento.getFormattedMessage() + " "
					+ (evento.getThrowableProxy() == null ? "" : ch.qos.logback.classic.spi.ThrowableProxyUtil.asString(evento.getThrowableProxy()));
			assertThat(tudo).doesNotContain("Limpeza de pele").doesNotContain("Massagem").doesNotContain("Design de sobrancelha").doesNotContain("R$ 120")
					.doesNotContain("Aceita cartão");
		}
	}

	@Test
	void cag2_13_so_le_a_base_dos_numeros_da_agenda_que_a_tela_edita() {
		jdbc.sql("UPDATE atendimento_config SET ia_base = 'sem a seção' WHERE numero_id = 8").update();
		jdbc.sql("INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (9, 'inst-sug-9', 'n9', now())").update();
		jdbc.sql(
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em, ia_base) VALUES (9, 'ia_primeiro', '{}', 'America/Sao_Paulo', now(), ?)")
				.param(BASE)
				.update();
		jdbc.sql("INSERT INTO agenda (id, nome, fuso, criado_em, atualizado_em) VALUES (2, 'Outra', 'America/Sao_Paulo', now(), now())").update();
		jdbc.sql("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (9, 2)").update();
		var r = sugestao.sugerir();
		assertThat(r.motivo()).as("o número 9 é de outra agenda: a base dele não entra").isEqualTo("sem_servicos_na_base");
		assertThat(chamadas.get()).isZero();
	}
}
