package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.RelogioDeTeste;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * D9, CA13.17 e CA13.18 em unidade, com threads reais: o registro das esperas em memória sob um monitor, {@code resolver},
 * {@code aplicarRecibo}, {@code soltar}, a fila dos 20 descartes mais novos, {@code idLegivel} e o destino divergente.
 */
@Timeout(60)
class EsperasDoGatewayTest {

	private static final String TEL_CLIENTE = "5542999990001";
	private static final String TEL_ATENDENTE = "5542991111000";
	private static final String JID = "5542999990001@s.whatsapp.net";

	private EsperasDoGateway esperas;

	@BeforeEach
	void criar() {
		esperas = new EsperasDoGateway(new RelogioDeTeste());
	}

	private Map<String, String> ids(String conversa) {
		var m = new HashMap<String, String>();
		m.put("conversaId", conversa);
		m.put("numeroRemetente", TEL_CLIENTE);
		m.put("numeroColaborador", TEL_ATENDENTE);
		m.put("jid", JID);
		return m;
	}

	private EsperasDoGateway.Espera registrar(String id) {
		return esperas.registrar(id, 77L, ids("c-77"));
	}

	private Map<String, Object> retorno(String id, String mensagemId, Object... extra) {
		var m = new LinkedHashMap<String, Object>();
		m.put("idPedido", id);
		if (mensagemId != null) {
			m.put("mensagemId", mensagemId);
		}
		m.put("status", "CONCLUIDO");
		for (int i = 0; i < extra.length; i += 2) {
			m.put((String) extra[i], extra[i + 1]);
		}
		return m;
	}

	private List<String> codigos() {
		return esperas.descartes().stream().map(d -> (String) d.get("codigo")).toList();
	}

	@Test
	void ca13_17_desconhecido_e_resolvido_uma_vez_depois_do_recibo() {
		assertThat(esperas.resolver("nao-existe", retorno("nao-existe", "m"))).isEqualTo("pedido_desconhecido");
		var e = registrar("p1");
		esperas.aplicarRecibo(e, "p1", "m1", true);
		assertThat(esperas.resolver("p1", retorno("p1", "m1"))).isNull();
		assertThat(e.futuro().isDone()).isTrue();
		assertThat(esperas.resolver("p1", retorno("p1", "m1"))).isEqualTo("repetido");
	}

	// port: test_qa_spec28_ataques.py::test_ca28_9_callbacks_em_threads_paralelas_resolvem_uma_vez
	@Test
	void ca13_17_o_mesmo_retorno_em_5_threads_ao_mesmo_tempo_resolve_uma_vez() throws Exception {
		var e = registrar("p1");
		esperas.aplicarRecibo(e, "p1", "m1", true);
		var resultados = emParalelo(5, () -> esperas.resolver("p1", retorno("p1", "m1")));
		assertThat(resultados.stream().filter(r -> r == null).count()).isEqualTo(1);
		assertThat(resultados.stream().filter("repetido"::equals).count()).isEqualTo(4);
	}

	// port: test_qa_spec28_ataques.py::test_volta1_antecipado_certo_repetido_em_threads_antes_do_recibo_resolve_uma_vez
	@Test
	void ca13_17_o_antecipado_repetido_em_threads_antes_do_recibo_resolve_uma_vez() throws Exception {
		var e = registrar("p1");
		var resultados = emParalelo(8, () -> esperas.resolver("p1", retorno("p1", "m1")));
		assertThat(resultados.stream().filter(r -> r == null).count()).isEqualTo(1);
		esperas.aplicarRecibo(e, "p1", "m1", true);
		assertThat(e.futuro().isDone()).isTrue();
		assertThat(e.futuro().get().get("mensagemId")).isEqualTo("m1");
	}

	// port: test_spec28_gateway.py::test_ca28_7_retorno_antes_do_recibo_vale
	@Test
	void ca13_17_o_retorno_antes_do_recibo_vale_quando_o_recibo_confirma_o_mensagem_id() {
		var e = registrar("p1");
		assertThat(esperas.resolver("p1", retorno("p1", "m1"))).isNull();
		assertThat(e.futuro().isDone()).as("ainda não: o recibo decide").isFalse();
		esperas.aplicarRecibo(e, "p1", "m1", true);
		assertThat(e.futuro().isDone()).isTrue();
		assertThat(e.mensagemId()).isEqualTo("m1");
		assertThat(codigos()).isEmpty();
	}

	// port: test_qa_spec28_ataques.py::test_ca28_8_antes_do_recibo_o_que_bate_vence_o_sem_mensagem_id
	@Test
	void ca13_17_antes_do_recibo_o_que_bate_o_mensagem_id_vence_o_sem_mensagem_id() throws Exception {
		var e = registrar("p1");
		esperas.resolver("p1", retorno("p1", null, "mensagens", List.of("sem id")));
		esperas.resolver("p1", retorno("p1", "m1", "mensagens", List.of("com id")));
		esperas.aplicarRecibo(e, "p1", "m1", true);
		assertThat(e.futuro().get().get("mensagens")).isEqualTo(List.of("com id"));
		assertThat(codigos()).containsExactly("repetido");
	}

	@Test
	void ca13_17_sem_nenhum_que_bata_o_sem_mensagem_id_vale() throws Exception {
		var e = registrar("p1");
		esperas.resolver("p1", retorno("p1", null));
		esperas.resolver("p1", retorno("p1", "outro"));
		esperas.aplicarRecibo(e, "p1", "m1", true);
		assertThat(e.futuro().isDone()).isTrue();
		assertThat(codigos()).containsExactly("mensagem_id_diferente");
	}

	// port: test_spec28_gateway.py::test_ca28_8_retorno_antes_do_recibo_com_outro_mensagem_id_e_descartado, test_qa_spec28_ataques.py::test_ca28_8_retorno_errado_antes_do_recibo_nao_derruba_o_certo
	@Test
	void ca13_17_os_de_outro_mensagem_id_sao_descartados_quando_o_recibo_chega_e_o_certo_vale() {
		var e = registrar("p1");
		esperas.resolver("p1", retorno("p1", "errado"));
		esperas.resolver("p1", retorno("p1", "m1"));
		esperas.aplicarRecibo(e, "p1", "m1", true);
		assertThat(e.futuro().isDone()).isTrue();
		assertThat(codigos()).containsExactly("mensagem_id_diferente");
	}

	// port: test_qa_spec28_ataques.py::test_volta1_so_retornos_errados_antes_do_recibo_espera_o_certo
	@Test
	void ca13_17_so_errados_antes_do_recibo_o_futuro_espera_o_certo_depois() {
		var e = registrar("p1");
		esperas.resolver("p1", retorno("p1", "errado1"));
		esperas.resolver("p1", retorno("p1", "errado2"));
		esperas.aplicarRecibo(e, "p1", "m1", true);
		assertThat(e.futuro().isDone()).isFalse();
		assertThat(esperas.resolver("p1", retorno("p1", "m1"))).isNull();
		assertThat(e.futuro().isDone()).isTrue();
		assertThat(codigos()).hasSize(2).containsOnly("mensagem_id_diferente");
	}

	// port: test_volta1_limite_de_retornos_guardados_antes_do_recibo (test_spec28_gateway.py)
	@Test
	void ca13_17_o_sexto_guardado_antes_do_recibo_da_repetido() {
		var e = registrar("p1");
		for (int i = 1; i <= 5; i++) {
			assertThat(esperas.resolver("p1", retorno("p1", "m" + i))).isNull();
		}
		assertThat(esperas.resolver("p1", retorno("p1", "m6"))).isEqualTo("repetido");
		assertThat(esperas.resolver("p1", retorno("p1", "m1"))).as("o mesmo mensagemId de novo").isEqualTo("repetido");
		esperas.aplicarRecibo(e, "p1", "m3", true);
		assertThat(e.futuro().isDone()).isTrue();
	}

	// port: test_qa_spec28_ataques.py::test_volta1_mensagem_id_de_tipo_errado_vale_o_mesmo_antes_e_depois_do_recibo
	@Test
	void ca13_17_mensagem_id_que_nao_e_texto_da_diferente_antes_e_depois_do_recibo() {
		var e = registrar("p1");
		for (Object ruim : new Object[]{123, true, List.of("m1"), Map.of("a", 1), 1.5}) {
			assertThat(esperas.resolver("p1", retorno("p1", "x", "mensagemId", ruim))).as("antes " + ruim).isEqualTo("mensagem_id_diferente");
		}
		esperas.aplicarRecibo(e, "p1", "m1", true);
		for (Object ruim : new Object[]{123, true, List.of("m1")}) {
			assertThat(esperas.resolver("p1", retorno("p1", "x", "mensagemId", ruim))).as("depois " + ruim).isEqualTo("mensagem_id_diferente");
		}
		assertThat(e.futuro().isDone()).isFalse();
	}

	// port: test_qa_spec28_ataques.py::test_volta1_destino_divergente_antes_do_recibo_e_recusado_na_hora
	@Test
	void ca13_17_destino_divergente_e_recusado_na_hora_antes_do_recibo() {
		registrar("p1");
		assertThat(esperas.resolver("p1", retorno("p1", "m1", "numeroRemetente", "5500000000000"))).isEqualTo("destino_divergente");
	}

	// port: test_spec28_gateway.py::test_ca28_8_mensagem_id_diferente_depois_do_recibo_e_descartado
	@Test
	void ca13_17_depois_do_recibo_o_mensagem_id_diferente_e_descartado() {
		var e = registrar("p1");
		esperas.aplicarRecibo(e, "p1", "m1", true);
		assertThat(esperas.resolver("p1", retorno("p1", "outro"))).isEqualTo("mensagem_id_diferente");
		assertThat(e.futuro().isDone()).isFalse();
		assertThat(esperas.resolver("p1", retorno("p1", null))).as("sem mensagemId vale").isNull();
	}

	// port: test_spec28_gateway.py::test_volta1_retorno_antes_de_recibo_silencioso_e_descartado_e_nada_fica_pendurado, test_qa_spec28_ataques.py::test_ca28_9_antecipado_com_recibo_sem_espera_nao_vale_e_nao_fica_pendurado
	@Test
	void ca13_17_com_recibo_que_nao_espera_retorno_os_antecipados_sao_descartados() {
		var e = registrar("p1");
		esperas.resolver("p1", retorno("p1", "m1"));
		esperas.resolver("p1", retorno("p1", null));
		esperas.aplicarRecibo(e, "p1", "m1", false);
		assertThat(e.futuro().isDone()).isFalse();
		assertThat(codigos()).hasSize(2).containsOnly("repetido");
		esperas.soltar("p1", e);
		assertThat(esperas.resolver("p1", retorno("p1", "m1"))).isEqualTo("pedido_desconhecido");
	}

	// port: test_volta1_sem_retorno_cancela_o_future
	@Test
	void ca13_14_soltar_cancela_o_futuro_nao_resolvido_e_descarta_os_antecipados_como_repetido() {
		var e = registrar("p1");
		esperas.resolver("p1", retorno("p1", "m1"));
		esperas.soltar("p1", e);
		assertThat(e.futuro().isCancelled()).isTrue();
		assertThat(codigos()).containsExactly("repetido");
		assertThat(esperas.resolver("p1", retorno("p1", "m1"))).isEqualTo("pedido_desconhecido");
	}

	@Test
	void ca13_14_soltar_nao_cancela_o_futuro_ja_resolvido() {
		var e = registrar("p1");
		esperas.aplicarRecibo(e, "p1", "m1", true);
		esperas.resolver("p1", retorno("p1", "m1"));
		esperas.soltar("p1", e);
		assertThat(e.futuro().isCancelled()).isFalse();
		assertThat(e.futuro().isDone()).isTrue();
	}

	// port: test_spec28_gateway.py::test_ca28_25_retorno_de_a_com_dado_de_b_e_recusado, test_ca28_25_valor_qualquer_que_nao_bate_e_recusado
	@Test
	void ca13_18_identificador_presente_e_diferente_e_destino_divergente_inclusive_true_e_o_que_o_pedido_nao_tem() {
		var e = registrar("p1");
		esperas.aplicarRecibo(e, "p1", "m1", true);
		for (var campo : List.of("conversaId", "numeroRemetente", "numeroColaborador", "jid")) {
			for (Object ruim : new Object[]{true, "5500000000000", 999, List.of("x"), ""}) {
				assertThat(esperas.resolver("p1", retorno("p1", "m1", campo, ruim))).as(campo + "=" + ruim).isEqualTo("destino_divergente");
			}
		}
		// o numeroComandos que o pedido de cliente não tem
		assertThat(esperas.resolver("p1", retorno("p1", "m1", "numeroComandos", "5542991111000"))).isEqualTo("destino_divergente");
		assertThat(e.futuro().isDone()).isFalse();
	}

	@Test
	void ca13_18_um_int_e_comparado_como_texto_e_null_vale_como_ausente() {
		var e = esperas.registrar("p2", 5L, Map.of("conversaId", "12345", "numeroRemetente", TEL_CLIENTE, "numeroColaborador", TEL_ATENDENTE));
		esperas.aplicarRecibo(e, "p2", "m", true);
		assertThat(esperas.destinoDivergente(e, Map.of("conversaId", 12345))).isFalse();
		assertThat(esperas.destinoDivergente(e, Map.of("conversaId", 12346))).isTrue();
		var comNulo = new HashMap<String, Object>();
		comNulo.put("conversaId", null);
		assertThat(esperas.destinoDivergente(e, comNulo)).isFalse();
		assertThat(esperas.destinoDivergente(e, Map.of("jid", JID))).as("o pedido não tem jid esperado").isTrue();
	}

	// port: test_qa_spec28_ataques.py::test_descartes_guardam_so_os_20_mais_novos
	@Test
	void ca13_16_os_descartes_guardam_so_os_20_mais_novos_o_mais_novo_primeiro() {
		for (int i = 0; i < 25; i++) {
			esperas.descartar("repetido", "id-" + i);
		}
		var d = esperas.descartes();
		assertThat(d).hasSize(20);
		assertThat(d.getFirst().get("id_pedido")).isEqualTo("id-24");
		assertThat(d.getLast().get("id_pedido")).isEqualTo("id-5");
		assertThat(d.getFirst()).containsKeys("em", "codigo", "id_pedido");
	}

	// port: test_qa_spec28_ataques.py::test_ca28_25_id_pedido_ilegivel_nao_vai_ao_log_nem_a_fila
	@Test
	void ca13_16_o_id_pedido_so_vai_a_fila_quando_casa_a_forma_de_id() {
		assertThat(EsperasDoGateway.idLegivel("abc-123-DEF")).isEqualTo("abc-123-DEF");
		assertThat(EsperasDoGateway.idLegivel("a".repeat(64))).isNotNull();
		for (Object ruim : new Object[]{"a".repeat(65), "", "a b", "a/b", "id\n", "ação", 123, null, List.of("x"), "a_b"}) {
			assertThat(EsperasDoGateway.idLegivel(ruim)).as(String.valueOf(ruim)).isNull();
		}
		esperas.descartar("repetido", "id ilegível\nSEGREDO");
		assertThat(esperas.descartes().getFirst().get("id_pedido")).isNull();
	}

	// port: test_spec28_gateway.py::test_ca28_23_quinhentas_esperas_resolvidas_em_ordem_aleatoria
	@Test
	void ca13_17_500_esperas_resolvidas_em_ordem_aleatoria_entregam_cada_decisao_a_sua_tarefa() throws Exception {
		int n = 500;
		var ids = new ArrayList<String>();
		var esperasDe = new HashMap<String, EsperasDoGateway.Espera>();
		for (int i = 0; i < n; i++) {
			String id = "ped-" + i;
			ids.add(id);
			var e = esperas.registrar(id, (long) i, ids("c-" + i));
			esperasDe.put(id, e);
			esperas.aplicarRecibo(e, id, "m-" + i, true);
		}
		var embaralhados = new ArrayList<>(ids);
		Collections.shuffle(embaralhados, new java.util.Random(13));
		try (ExecutorService pool = Executors.newFixedThreadPool(16)) {
			var futuros = new ArrayList<Future<String>>();
			for (String id : embaralhados) {
				futuros.add(pool.submit(Propaga.call(() -> esperas.resolver(id, retorno(id, "m-" + id.substring(4), "marca", id)))));
			}
			for (var f : futuros) {
				assertThat(f.get(30, TimeUnit.SECONDS)).isNull();
			}
		}
		for (String id : ids) {
			assertThat(esperasDe.get(id).futuro().get(1, TimeUnit.SECONDS).get("marca")).isEqualTo(id);
		}
	}

	@Test
	void ca13_17_resolver_decide_sob_o_monitor_e_completa_o_futuro_fora_dele() throws Exception {
		// um dependente do futuro que volta a chamar o registro não pode travar: o futuro completa fora do monitor
		var e = registrar("p1");
		esperas.aplicarRecibo(e, "p1", "m1", true);
		var voltou = new CountDownLatch(1);
		var dentro = new AtomicInteger();
		CompletableFuture<Map<String, Object>> f = e.futuro();
		f.thenAccept(m -> {
			dentro.set(esperas.descartes().size() + 1);
			esperas.descartar("teste", "x");
			voltou.countDown();
		});
		assertThat(esperas.resolver("p1", retorno("p1", "m1"))).isNull();
		assertThat(voltou.await(5, TimeUnit.SECONDS)).isTrue();
	}

	// port: test_spec28_gateway.py::test_ca28_14_reinicio_ignora_o_retorno_antigo_e_refaz_com_outro_id (a espera em memória não sobrevive a um reinício)
	@Test
	void ca13_17_um_novo_registro_nao_conhece_o_idpedido_do_anterior_e_o_refeito_tem_outro_id() {
		var e = registrar("antigo");
		esperas.aplicarRecibo(e, "antigo", "m1", true);
		var depoisDoReinicio = new EsperasDoGateway(new RelogioDeTeste());
		assertThat(depoisDoReinicio.resolver("antigo", retorno("antigo", "m1"))).isEqualTo("pedido_desconhecido");
		var novo = depoisDoReinicio.registrar("novo", 77L, ids("c-77"));
		depoisDoReinicio.aplicarRecibo(novo, "novo", "m2", true);
		assertThat(depoisDoReinicio.resolver("novo", retorno("novo", "m2"))).isNull();
	}

	private <T> List<T> emParalelo(int n, java.util.concurrent.Callable<T> tarefa) throws Exception {
		var largada = new CountDownLatch(1);
		try (ExecutorService pool = Executors.newFixedThreadPool(n)) {
			var fs = new ArrayList<Future<T>>();
			for (int i = 0; i < n; i++) {
				fs.add(pool.submit(Propaga.call(() -> {
					largada.await();
					return tarefa.call();
				})));
			}
			largada.countDown();
			var r = new ArrayList<T>();
			for (var f : fs) {
				r.add(f.get(30, TimeUnit.SECONDS));
			}
			return r;
		}
	}

	@SuppressWarnings("unused")
	private static final Duration NAO_USADO = Duration.ZERO;
}
