package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * CA15.23 (spec 15): volume (90 dias, 5 numeros, 500 conversas e 50 mil mensagens: mensagens_recebidas = 30000 e transferencias = 500,
 * indicadores e CSV em menos de 2 s cada) e concorrencia (20 leituras simultaneas dao todas 200 e os indicadores dao o mesmo corpo).
 * Portes de test_spec14_indicadores.py::test_volume_90_dias_50_mil_mensagens e test_leituras_simultaneas_dao_o_mesmo_resultado.
 */
@Timeout(240)
class VolumeEConcorrenciaDosIndicadoresTest extends BaseDosIndicadores {

	private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

	@Autowired
	DataSource dados;

	// port: test_spec14_indicadores.py::test_volume_90_dias_50_mil_mensagens
	@Test
	void ca15_23_volume_90_dias_5_numeros_500_conversas_50_mil_mensagens_em_menos_de_2_s() throws Exception {
		var numeros = new ArrayList<Long>(List.of(numA, numB));
		for (int i = 0; i < 3; i++) {
			numeros.add(semearNumero("vol-" + i, "Vol " + i, 0, 1, "conectado", null, null));
		}
		var conversas = new ArrayList<Long>();
		for (int i = 0; i < 500; i++) {
			conversas.add(conv(numeros.get(i % numeros.size()), String.format("55429200%05d@s.whatsapp.net", i)));
		}
		LocalDateTime inicio = LocalDateTime.of(2026, 7, 19, 8, 0, 0);
		String[] papeis = {"user", "user", "assistant", "user", "atendente"};
		try (Connection c = dados.getConnection()) {
			boolean auto = c.getAutoCommit();
			c.setAutoCommit(false);
			try (var m = c.prepareStatement("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, 'x@s.whatsapp.net', "
					+ "?, 'mensagem', ?)")) {
				for (int i = 0; i < 50_000; i++) {
					m.setLong(1, conversas.get(i % 500));
					m.setString(2, papeis[(i / 500) % 5]);
					m.setString(3, inicio.plusSeconds(i * 155L).format(ISO));
					m.addBatch();
				}
				m.executeBatch();
			}
			try (var p = c.prepareStatement("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em, duracao_ms, "
					+ "acao) VALUES (?, ?, 'real', ?, ?, ?, 'responder')");
					var e = c.prepareStatement("INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) VALUES "
							+ "(?, 'estado_alterado', 'ia', 'humano', 'ia', '{}', ?)")) {
				for (int i = 0; i < 500; i++) {
					String em = inicio.plusDays(i % 89).plusHours(1).format(ISO);
					p.setString(1, "vol-" + i);
					p.setLong(2, conversas.get(i));
					p.setString(3, em);
					p.setString(4, em);
					p.setLong(5, 1000 + i);
					p.addBatch();
					e.setLong(1, conversas.get(i));
					e.setString(2, em);
					e.addBatch();
				}
				p.executeBatch();
				e.executeBatch();
			}
			c.commit();
			c.setAutoCommit(auto);
		}
		// Em produção o autovacuum já analisou as tabelas grandes; aqui a carga é de um instante antes, e se o autoanalyze chega antes ou depois da primeira
		// consulta o planejador escolhe planos diferentes (com o mesmo código, o tempo varia). ANALYZE é do dono da tabela; fica fora da janela medida
		try (Connection dono = br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().comoDonoSemCliente().getConnection();
				var s = dono.createStatement()) {
			s.execute("ANALYZE mensagem, conversa, atendimento_pedido, atendimento_evento, numero, atendimento_conversa");
		}
		// Aquecimento fora da janela medida: a primeira chamada paga o carregamento das classes e o JIT (constante: ~0,2 s medidos aqui, 0,49 s a primeira chamada contra 0,29 s a
		// segunda; sob disputa de CPU, como nos 4 shards da esteira, a constante também incha), que não cresce com o volume; o que o teste mede é a consulta de 90 dias, não a JVM fria. Limite de 2 s intacto.
		ind("2026-07-19", "2026-07-19");
		csv("2026-07-19", "2026-07-19");
		long t0 = System.nanoTime();
		var d = ind("2026-07-19", "2026-10-16");
		double s = (System.nanoTime() - t0) / 1e9;
		assertThat(d.path("volume").path("mensagens_recebidas").asInt()).isEqualTo(30_000);
		assertThat(d.path("transferencias").path("total").asInt()).isEqualTo(500);
		assertThat(s).as("indicadores em %.2f s", s).isLessThan(2.0);
		t0 = System.nanoTime();
		var r = csv("2026-07-19", "2026-10-16");
		s = (System.nanoTime() - t0) / 1e9;
		assertThat(r.status()).isEqualTo(200);
		assertThat(s).as("csv em %.2f s", s).isLessThan(2.0);
	}

	// port: test_spec14_indicadores.py::test_leituras_simultaneas_dao_o_mesmo_resultado
	@Test
	void ca15_23_20_leituras_simultaneas_dao_todas_200_e_os_indicadores_o_mesmo_corpo() {
		montarCenario();
		String esperado = obter(IND, "desde", "2026-10-12", "ate", "2026-10-14", "numero_id", String.valueOf(numA)).corpo();
		var tarefas = new ArrayList<Callable<Resp>>();
		for (int i = 0; i < 20; i++) {
			int k = i % 3;
			tarefas.add(() -> k == 0 ? obter(SR) : k == 1 ? obter(CSV, "desde", "2026-10-12", "ate", "2026-10-14")
					: obter(IND, "desde", "2026-10-12", "ate", "2026-10-14", "numero_id", String.valueOf(numA)));
		}
		var respostas = emParalelo(tarefas);
		assertThat(respostas).hasSize(20);
		for (int i = 0; i < respostas.size(); i++) {
			assertThat(respostas.get(i).status()).as("leitura " + i).isEqualTo(200);
			if (i % 3 == 2) {
				assertThat(respostas.get(i).corpo()).as("leitura " + i).isEqualTo(esperado);
			}
		}
	}

	@Test
	void ca15_23_leituras_simultaneas_com_escrita_no_meio_nao_dao_500() {
		montarCenario();
		long c = conv(numA, "5542999990077@s.whatsapp.net");
		var tarefas = new ArrayList<Callable<Resp>>();
		for (int i = 0; i < 12; i++) {
			int k = i;
			tarefas.add(() -> {
				if (k % 4 == 3) {
					msg(c, "user", "2026-10-13T12:0" + (k % 10) + ":00");
				}
				return k % 2 == 0 ? obter(IND, "desde", "2026-10-12", "ate", "2026-10-14") : obter(SR);
			});
		}
		for (var r : emParalelo(tarefas)) {
			assertThat(r.status()).isEqualTo(200);
		}
	}
}
