package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA12.15 (isolamento por conversa_id e numero_id, garantia 3) e CA12.16 (concorrência na mesma conversa, com threads reais:
 * o webhook sempre responde 200, nenhuma exceção de banco trancado, ordem de chegada, uma transição só).
 */
@Timeout(300)
class IsolamentoEConcorrenciaTest extends BaseDoAtendimento {

	// ---------------- CA12.15 ----------------

	// port: test_spec04_atendimento.py::test_ca04_9_mesmo_cliente_dois_numeros_estados_independentes
	@Test
	void ca12_15_o_mesmo_cliente_em_dois_numeros_tem_duas_conversas_com_estados_eventos_e_responder_em_independentes() {
		config(numA, "modo", "ia_primeiro");
		config(numB, "modo", "ia_primeiro", "agrupamento_s", 30);
		postar("atend-a", msg(CLI).texto("oi A"));
		postar("atend-b", msg(CLI).texto("oi B"));
		esperarMensagens(numA, CLI, 1);
		esperarMensagens(numB, CLI, 1);
		long ca = conversaId(numA, CLI);
		long cb = conversaId(numB, CLI);
		assertThat(ca).isNotEqualTo(cb);
		assertThat(contar("atendimento_conversa", "")).isEqualTo(2);
		atendenteDiz(CLI, "atend-a", "respondo no A");
		esperarMensagens(numA, CLI, 2);
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(estadoDe(numB, CLI)).isEqualTo("ia");
		assertThat(eventos(ca)).hasSize(1);
		assertThat(eventos(cb)).isEmpty();
		assertThat(papeis(numA, CLI)).containsExactly("user", "atendente");
		assertThat(papeis(numB, CLI)).containsExactly("user");
		assertThat(linhaDe(ca).get("responder_em")).as("A zerou ao ir para humano").isNull();
		assertThat(linhaDe(cb).get("responder_em")).as("B mantém o seu, com o agrupamento de B").isEqualTo("2026-10-12T10:00:30");
		estado.mudarEstado(cb, "silenciada", "painel");
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(estadoDe(numB, CLI)).isEqualTo("silenciada");
	}

	@Test
	void ca12_15_o_comando_ia_em_atend_a_nao_mexe_na_conversa_do_mesmo_cliente_em_atend_b() {
		long a = semearConversa(numA, CLI, "Maria", "humano");
		long b = semearConversa(numB, CLI, "Maria", "humano");
		assertThat(comando("#ia " + CLI_TEL)).isEqualTo("✅ IA reativada para Maria");
		assertThat(linhaDe(a).get("estado")).isEqualTo("ia");
		assertThat(linhaDe(b).get("estado")).isEqualTo("humano");
		int antes = envios().size();
		postar("atend-b", msg(B_JID).deMim().texto("#silenciar " + CLI_TEL));
		esperarEnvios(antes + 1);
		assertThat(linhaDe(b).get("estado")).isEqualTo("silenciada");
		assertThat(linhaDe(a).get("estado")).isEqualTo("ia");
		var ultimo = todosOsEnvios().getLast();
		assertThat(ultimo.instancia()).as("a resposta sai pelo chat de B, nunca pelo de A nem para o cliente").isEqualTo("atend-b");
		assertThat(ultimo.number()).isEqualTo(B_JID);
	}

	// port: test_spec04_atendimento.py::test_mesmo_key_id_em_dois_numeros_sao_mensagens_diferentes
	@Test
	void ca12_15_o_mesmo_key_id_em_dois_numeros_sao_duas_mensagens() {
		postar("atend-a", msg(CLI, "IGUAL").texto("oi"));
		postar("atend-b", msg(CLI, "IGUAL").texto("oi"));
		esperarMensagens(numA, CLI, 1);
		esperarMensagens(numB, CLI, 1);
		assertThat(mensagensDe(numA, CLI)).hasSize(1);
		assertThat(mensagensDe(numB, CLI)).hasSize(1);
	}

	@Test
	void ca12_15_o_realerta_so_olha_o_grupo_do_proprio_numero() {
		long a = semearConversa(numA, CLI, "Maria", "humano");
		long b = semearConversa(numB, CLI, "Maria", "humano");
		jdbc.sql("UPDATE atendimento_conversa SET ultimo_humano_em = '2026-10-12T08:00:00' WHERE conversa_id IN (?, ?)").params(a, b).update();
		config(numA, "grupo_interno_jid", GRUPO_INTERNO, "alerta_sem_resposta_min", 10);
		aguardando(b, "2026-10-12T08:00:00", "x", 0);
		assertThat(realertas.realertar()).as("B não tem grupo configurado: nada").isZero();
		assertThat(envios()).isEmpty();
	}

	// revisão por leitura (CA12.15, última linha), automatizada: nenhuma consulta filtra só por jid
	@Test
	void ca12_15_nenhuma_consulta_da_12a_filtra_so_por_jid() throws IOException {
		var literal = Pattern.compile("\"(?:[^\"\\\\]|\\\\.)*\"");
		var sql = Pattern.compile("\\.sql\\(((?:\\s*\"(?:[^\"\\\\]|\\\\.)*\"\\s*\\+?)+)\\)", Pattern.DOTALL);
		var filtroPorJid = Pattern.compile("(WHERE|AND|OR|\\()\\s*[\\w.]*\\bjid\\s*(=|IN)", Pattern.CASE_INSENSITIVE);
		var ofensores = new ArrayList<String>();
		int consultas = 0;
		try (Stream<Path> s = Files.walk(Path.of("src/main/java/br/com/confirmia/assistente/atendimento"))) {
			for (Path p : s.filter(f -> f.toString().endsWith(".java")).toList()) {
				String fonte = Files.readString(p);
				var m = sql.matcher(fonte);
				while (m.find()) {
					var partes = new StringBuilder();
					var l = literal.matcher(m.group(1));
					while (l.find()) {
						partes.append(l.group(), 1, l.group().length() - 1);
					}
					String consulta = partes.toString();
					consultas++;
					if (filtroPorJid.matcher(consulta).find() && !consulta.contains("numero_id") && !consulta.contains("conversa_id")
							&& !consulta.contains("c.id")) {
						ofensores.add(p.getFileName() + ": " + consulta);
					}
				}
			}
		}
		assertThat(consultas).as("a 12a tem consultas SQL em src/main/.../atendimento").isPositive();
		assertThat(ofensores).isEmpty();
	}

	// ---------------- CA12.16 ----------------

	// port: test_spec04_atendimento.py::test_concorrencia_cliente_e_atendente_mesmo_jid_e_jids_diferentes
	@Test
	void ca12_16_vinte_webhooks_do_mesmo_jid_enviados_juntos_dao_uma_conversa_e_uma_transicao_so() {
		List<Callable<Object>> tarefas = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			int n = i;
			tarefas.add(() -> postar("atend-a", msg(CLI, "C" + n).texto("c" + n)));
			tarefas.add(() -> postar("atend-a", msg(CLI, "A" + n).deMim().texto("a" + n)));
		}
		emParalelo(tarefas);
		esperarMensagens(numA, CLI, 20);
		assertThat(contar("conversa", "jid = ? AND numero_id = ?", CLI, numA)).isEqualTo(1);
		assertThat(mensagensDe(numA, CLI)).hasSize(20);
		long c = conversaId(numA, CLI);
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(eventos(c).stream().filter(e -> "estado_alterado".equals(e.get("tipo"))).count()).isEqualTo(1);
		assertThat(eventos(c).stream().filter(e -> "ia".equals(e.get("de")) && "humano".equals(e.get("para"))).count()).isEqualTo(1);
		esperarAte(() -> locks.quantos() == 0, 15);
		assertThat(log.linhas().stream().filter(l -> l.startsWith("ERROR "))).as(log.tudo()).isEmpty();
	}

	// port: test_spec04_atendimento.py::test_concorrencia_cliente_e_atendente_mesmo_jid_e_jids_diferentes (D7 da spec 08: ordem de chegada)
	@Test
	void ca12_16_mensagens_em_rajada_ficam_na_ordem_de_chegada() {
		for (int i = 0; i < 20; i++) {
			postar("atend-a", i % 2 == 0 ? msg(CLI, "O" + i).texto("m" + i) : msg(CLI, "O" + i).deMim().texto("m" + i));
		}
		esperarMensagens(numA, CLI, 20);
		assertThat(mensagensDe(numA, CLI).stream().map(m -> (String) m.get("wa_msg_id")).toList())
				.containsExactlyElementsOf(java.util.stream.IntStream.range(0, 20).mapToObj(i -> "O" + i).toList());
		assertThat(eventos(conversaId(numA, CLI))).hasSize(1);
	}

	// port: test_spec04_atendimento.py::test_concorrencia_primeira_mensagem_mesmo_jid_uma_conversa
	@Test
	void ca12_16_a_primeira_mensagem_de_webhooks_simultaneos_cria_uma_conversa_so() {
		List<Callable<Object>> tarefas = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			boolean deMim = i % 2 == 1;
			int n = i;
			tarefas.add(() -> postar("atend-a", deMim ? msg(CLI).deMim().texto("m" + n) : msg(CLI).texto("m" + n)));
		}
		emParalelo(tarefas);
		esperarMensagens(numA, CLI, 20);
		assertThat(contar("conversa", "jid = ?", CLI)).isEqualTo(1);
		assertThat(mensagensDe(numA, CLI)).hasSize(20);
		assertThat(eventos(conversaId(numA, CLI))).hasSize(1);
	}

	@Test
	void ca12_16_duplicatas_simultaneas_do_mesmo_key_id_gravam_uma_vez() {
		List<Callable<Object>> tarefas = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			tarefas.add(() -> postar("atend-a", msg(CLI, "REENTREGA").texto("oi")));
		}
		emParalelo(tarefas);
		aquietarAtendimento();
		assertThat(mensagensDe(numA, CLI)).hasSize(1);
		assertThat(contar("webhook_evento", "numero_id = ? AND wa_msg_id = 'REENTREGA'", numA)).isEqualTo(1);
	}

	// port: test_spec04_atendimento.py::test_concorrencia_bloqueio_no_meio_das_mensagens
	@Test
	void ca12_16_o_bloqueio_aplicado_no_meio_de_uma_rajada_deixa_a_conversa_silenciada_para_sempre() throws Exception {
		clienteDiz("primeira");
		esperarMensagens(numA, CLI, 1);
		var largada = new CountDownLatch(1);
		List<Callable<Object>> tarefas = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			int n = i;
			tarefas.add(() -> postar("atend-a", msg(CLI).texto("c" + n)));
		}
		for (int i = 0; i < 5; i++) {
			int n = i;
			tarefas.add(() -> postar("atend-a", msg(CLI).deMim().texto("a" + n)));
		}
		tarefas.add(7, () -> {
			bloqueios.bloquear(numA, CLI, "meio da rajada");
			largada.countDown();
			return null;
		});
		emParalelo(tarefas);
		esperarMensagens(numA, CLI, 16);
		assertThat(largada.await(5, TimeUnit.SECONDS)).isTrue();
		assertThat(estadoDe(numA, CLI)).isEqualTo("silenciada");
		assertThat(mensagensDe(numA, CLI)).hasSize(16);
		var tipos = eventos(conversaId(numA, CLI)).stream().map(e -> (String) e.get("tipo")).toList();
		assertThat(tipos.stream().filter("bloqueado"::equals).count()).isLessThanOrEqualTo(1);
		assertThat(tipos.stream().filter("estado_alterado"::equals).count()).isLessThanOrEqualTo(1);
		assertThat(tipos.getLast()).as("nenhum evento depois do bloqueio").isEqualTo("bloqueado");
		// e nenhuma mensagem seguinte a tira de lá
		clienteDiz("depois");
		atendenteDiz("depois também");
		esperarMensagens(numA, CLI, 18);
		assertThat(estadoDe(numA, CLI)).isEqualTo("silenciada");
	}

	// novo: mudar_estado em 10 threads contra registrar_atendente
	@Test
	void ca12_16_mudar_estado_em_10_threads_contra_o_atendente_termina_coerente_sem_excecao_de_banco() {
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		String[] alvos = {"ia", "humano", "silenciada"};
		List<Callable<Object>> tarefas = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			String alvo = alvos[i % 3];
			tarefas.add(() -> estado.mudarEstado(c, alvo, "painel"));
			int n = i;
			tarefas.add(() -> postar("atend-a", msg(CLI, "AT" + n).deMim().texto("at" + n)));
		}
		emParalelo(tarefas);
		esperarMensagens(numA, CLI, 11);
		aquietarAtendimento();
		var evs = eventos(c);
		String atual = "ia";
		for (var e : evs) {
			assertThat(e.get("de")).as("um evento por transição efetiva, em cadeia").isEqualTo(atual);
			assertThat(e.get("para")).isNotEqualTo(atual);
			atual = (String) e.get("para");
		}
		assertThat(estadoDe(numA, CLI)).isEqualTo(atual);
		assertThat(mensagensDe(numA, CLI)).hasSize(11);
		assertThat(log.linhas().stream().filter(l -> l.startsWith("ERROR "))).as(log.tudo()).isEmpty();
		assertThat(log.tudo().toLowerCase()).doesNotContain("database is locked").doesNotContain("sqlite_busy");
	}

	// port: test_spec04_atendimento.py::test_concorrencia (jids diferentes não esperam um pelo outro)
	@Test
	void ca12_16_a_rajada_em_jids_diferentes_nao_espera_um_pelo_outro() throws Exception {
		var segurando = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var t = new Thread(Propaga.run(() -> locks.comLock(numA, CLI, () -> {
			segurando.countDown();
			try {
				soltar.await(20, TimeUnit.SECONDS);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return null;
		})));
		t.start();
		assertThat(segurando.await(10, TimeUnit.SECONDS)).isTrue();
		postar("atend-a", msg(CLI).texto("espera o lock"));
		postar("atend-a", msg(CLI2).texto("passa direto"));
		postar("atend-b", msg(CLI).texto("outro número passa direto"));
		esperarMensagens(numA, CLI2, 1);
		esperarMensagens(numB, CLI, 1);
		assertThat(mensagensDe(numA, CLI)).as("CLI espera o lock da sua conversa").isEmpty();
		soltar.countDown();
		t.join(10_000);
		esperarMensagens(numA, CLI, 1);
		esperarAte(() -> locks.quantos() == 0, 15);
	}

	@Test
	void ca12_16_rajada_em_varios_jids_e_numeros_dos_dois_lados_termina_sem_erro() {
		List<Callable<Object>> tarefas = new ArrayList<>();
		for (int i = 0; i < 15; i++) {
			int n = i;
			tarefas.add(() -> postar("atend-a", msg(CLI, "X" + n).texto("c" + n)));
			tarefas.add(() -> postar("atend-a", msg(CLI, "Y" + n).deMim().texto("a" + n)));
			tarefas.add(() -> postar("atend-a", msg(CLI2, "Z" + n).texto("x" + n)));
			tarefas.add(() -> postar("atend-a", msg(CLI, "X" + n).texto("c" + n)));
			tarefas.add(() -> postar("atend-b", msg(CLI, "X" + n).texto("b" + n)));
		}
		emParalelo(tarefas);
		esperarMensagens(numA, CLI, 30);
		esperarMensagens(numA, CLI2, 15);
		esperarMensagens(numB, CLI, 15);
		aquietarAtendimento();
		assertThat(mensagensDe(numA, CLI)).hasSize(30);
		assertThat(mensagensDe(numA, CLI2)).hasSize(15);
		assertThat(mensagensDe(numB, CLI)).hasSize(15);
		assertThat(contar("atendimento_conversa", "")).isEqualTo(3);
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(estadoDe(numA, CLI2)).isEqualTo("ia");
		assertThat(estadoDe(numB, CLI)).isEqualTo("ia");
		assertThat(locks.quantos()).isZero();
		assertThat(log.linhas().stream().filter(l -> l.startsWith("ERROR "))).as(log.tudo()).isEmpty();
	}
}
