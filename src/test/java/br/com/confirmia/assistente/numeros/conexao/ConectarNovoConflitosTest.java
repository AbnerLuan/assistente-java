package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.Propaga;

/** CA07.3 (409 e corridas) e CA07.7 (cadastro durante a criacao, D6): conectar-novo no PESSOAL. */
class ConectarNovoConflitosTest extends BaseDeConexao {

	private static final String DETAIL_409 = ConectarNovoTest.DETAIL_409;
	private static final String CRIANDO = "Conexão sendo criada pelo painel";

	// port: test_conectar_novo_instancia_ja_no_bot_409_sem_evolution
	@Test
	void ca07_3_instancia_ja_no_bot_da_409_sem_nenhum_pedido_a_evolution() {
		semearNumero("joao-vendas");
		espera(conectarNovo("joao-vendas", "J"), 409, DETAIL_409);
		assertThat(evo.pedidos()).isEmpty();
		assertThat(contarNumeros()).isEqualTo(2);
	}

	// port: test_conectar_novo_existe_na_evolution_mas_nao_no_bot_409
	@Test
	void ca07_3_instancia_listada_pelo_fetch_da_409_sem_create() {
		evo.instancia("joao-vendas", "open", JID_B);
		espera(conectarNovo("joao-vendas", "J"), 409, DETAIL_409);
		assertThat(evo.chamadas("create")).isEmpty();
		assertThat(evo.chamadas("delete")).isEmpty();
		assertThat(linha("joao-vendas")).isNull();
		assertThat(estado.emCriacao("joao-vendas")).isFalse();
	}

	// port: test_conectar_novo_list_completa_do_fetch_nao_confunde_nomes
	@Test
	void ca07_3_fetch_que_lista_todas_as_instancias_nao_confunde_nomes() {
		evo.listarTudoNoFetch(true);
		evo.instancia("joao-vendas-2", "open", JID_B);
		evo.instancia("outra", "open", JID_B);
		var r = conectarNovo("joao-vendas", "J");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
	}

	// port: test_conectar_novo_create_already_in_use_409_sem_excluir, test_volta1_create_403_already_in_use_nenhum_delete
	@Test
	void ca07_3_create_com_already_in_use_da_409_sem_delete_e_nao_toca_a_instancia_do_outro() {
		evo.instancia("joao-vendas", "open", JID_B);
		evo.fetchVazio(true); // o fetch nao a lista, mas o create acusa o nome em uso
		espera(conectarNovo("joao-vendas", "J"), 409, DETAIL_409);
		assertThat(evo.chamadas("delete")).isEmpty();
		assertThat(evo.instancias().get("joao-vendas").ownerJid).isEqualTo(JID_B);
		assertThat(linha("joao-vendas")).isNull();
	}

	// port: test_volta1_create_already_in_use_variantes_nenhum_delete
	@ParameterizedTest
	@ValueSource(strings = {"emuso-400", "emuso-403", "emuso-409", "emuso-caixa"})
	void ca07_3_create_400_403_409_com_already_in_use_em_qualquer_caixa_da_409_sem_delete(String modo) {
		evo.falhar("create", modo);
		espera(conectarNovo("joao-vendas", "J"), 409, DETAIL_409);
		assertThat(evo.chamadas("delete")).isEmpty();
		assertThat(linha("joao-vendas")).isNull();
		assertThat(estado.emCriacao("joao-vendas")).isFalse();
	}

	// port: test_corrida_unique_do_banco_resolve_409_e_exclui_o_que_criou, test_volta2_unique_do_banco_token_diferente_nao_exclui
	@Test
	void ca07_3_insert_recusado_pelo_unique_depois_do_create_desfaz_pelo_token_e_da_409() {
		evo.aoCriar(nome -> semearNumero(nome)); // outra escrita ocupa a linha no meio-tempo
		espera(conectarNovo("joao-vendas", "J"), 409, DETAIL_409);
		assertThat(evo.chamadas("delete")).hasSize(1);
		assertThat(evo.instancias()).doesNotContainKey("joao-vendas");
		assertThat(contarNumeros()).as("so o principal e a linha que a outra escrita pos").isEqualTo(2);
		assertThat(estado.emCriacao("joao-vendas")).isFalse();
	}

	@Test
	void ca07_3_insert_recusado_pelo_unique_com_token_trocado_nao_exclui() {
		evo.aoCriar(nome -> {
			semearNumero(nome);
			evo.instancias().get(nome).token = "token-de-outra-instalacao";
		});
		espera(conectarNovo("joao-vendas", "J"), 409, DETAIL_409);
		assertThat(evo.chamadas("delete")).isEmpty();
	}

	// port: test_corrida_duas_conectar_novo_mesma_instancia_201_e_409
	@RepeatedTest(3)
	void ca07_3_duas_chamadas_simultaneas_da_um_201_e_um_409_com_um_create_so() throws Exception {
		evo.atrasar("create", 250);
		var r = emParalelo(List.<Supplier<MvcResult>>of(() -> conectarNovo("joao-vendas", "A"),
				() -> conectarNovo("joao-vendas", "B")));
		assertThat(r.stream().map(x -> status(x)).sorted().toList()).containsExactly(201, 409);
		var perdedor = r.stream().filter(x -> status(x) == 409).findFirst().orElseThrow();
		assertThat(corpo(perdedor).get("detail").asString()).isEqualTo(DETAIL_409);
		assertThat(evo.chamadas("create")).hasSize(1);
		assertThat(evo.chamadas("delete")).isEmpty();
		assertThat(contarNumeros()).isEqualTo(2);
		assertThat(estado.emCriacao("joao-vendas")).isFalse();
	}

	// port: test_corrida_cinco_conectar_novo_mesma_instancia
	@RepeatedTest(3)
	void ca07_3_cinco_chamadas_simultaneas_da_um_201_e_quatro_409_com_um_create_so() throws Exception {
		evo.atrasar("create", 300);
		var tarefas = new ArrayList<Supplier<MvcResult>>();
		for (int i = 0; i < 5; i++) {
			tarefas.add(() -> conectarNovo("joao-vendas", "A"));
		}
		var r = emParalelo(tarefas);
		assertThat(r.stream().filter(x -> status(x) == 201)).hasSize(1);
		assertThat(r.stream().filter(x -> status(x) == 409)).hasSize(4);
		assertThat(evo.chamadas("create")).hasSize(1);
		assertThat(evo.chamadas("delete")).isEmpty();
		assertThat(contarNumeros()).isEqualTo(2);
	}

	// port: test_corrida_instancias_diferentes_todas_201
	@Test
	void ca07_3_instancias_diferentes_simultaneas_dao_todas_201() throws Exception {
		evo.atrasar("create", 200);
		var r = emParalelo(List.<Supplier<MvcResult>>of(() -> conectarNovo("joao-vendas", "A"),
				() -> conectarNovo("b", "B"), () -> conectarNovo("c", "C"), () -> conectarNovo("nova-1", "N")));
		assertThat(r).allSatisfy(x -> assertThat(status(x)).as(texto(x)).isEqualTo(201));
		assertThat(evo.chamadas("create")).hasSize(4);
		assertThat(contarNumeros()).isEqualTo(5);
	}

	// ---------------------------------------------------------------- CA07.7

	// port: test_volta2_post_numeros_com_criando_409_sem_gravar_nem_evolution
	@Test
	void ca07_7_cadastro_durante_a_criacao_da_409_sem_gravar_nem_chamar_a_evolution() {
		estado.marcarCriando("joao-vendas");
		espera(cadastrar("joao-vendas", "J"), 409, CRIANDO);
		assertThat(linha("joao-vendas")).isNull();
		assertThat(evo.pedidos()).isEmpty();
	}

	// port: test_volta2_post_numeros_depois_do_criando_liberado_funciona
	@Test
	void ca07_7_depois_que_a_criacao_termina_com_falha_o_mesmo_post_da_201() {
		evo.falhar("create", "licenca");
		espera502(conectarNovo("joao-vendas", "J"), "evolution_licenca");
		evo.zerar();
		var r = cadastrar("joao-vendas", "J");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
	}

	@Test
	void ca07_7_cadastro_com_outra_instancia_durante_a_criacao_nao_e_afetado() {
		estado.marcarCriando("joao-vendas");
		assertThat(status(cadastrar("b", "B"))).isEqualTo(201);
	}

	@Test
	void ca07_7_cadastro_no_meio_de_uma_criacao_real_da_409_e_a_criacao_termina_em_201() throws Exception {
		var criando = new CountDownLatch(1);
		evo.aoReceber("create", p -> criando.countDown());
		evo.atrasar("create", 600);
		var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
		try {
			var futuro = pool.submit(Propaga.call(() -> conectarNovo("joao-vendas", "J")));
			assertThat(criando.await(10, TimeUnit.SECONDS)).isTrue();
			var cadastro = cadastrar("joao-vendas", "J");
			espera(cadastro, 409, CRIANDO);
			assertThat(evo.chamadas("webhook")).as("o cadastro barrado nao chamou a Evolution").isEmpty();
			assertThat(status(futuro.get(30, TimeUnit.SECONDS))).isEqualTo(201);
			assertThat(contarNumeros()).isEqualTo(2);
		}
		finally {
			pool.shutdownNow();
		}
	}

	// port: test_volta2_corrida_conectar_novo_e_post_numeros_mesma_instancia
	@RepeatedTest(6)
	void ca07_7_corrida_entre_conectar_novo_e_post_numeros_tem_um_vencedor_e_nunca_desfaz_por_unique() throws Exception {
		evo.atrasar("create", 120);
		var r = emParalelo(List.<Supplier<MvcResult>>of(() -> conectarNovo("joao-vendas", "A"),
				() -> cadastrar("joao-vendas", "B")));
		var conectar = r.get(0);
		var post = r.get(1);
		assertThat(contarNumeros()).as("so um vencedor grava").isEqualTo(2);
		assertThat(evo.chamadas("delete")).as("nunca ha create desfeito por UNIQUE").isEmpty();
		if (status(conectar) == 201) {
			assertThat(status(post)).isEqualTo(409);
			assertThat(corpo(post).get("detail").asString()).isIn(CRIANDO, "Conexão já cadastrada");
			assertThat(evo.chamadas("create")).hasSize(1);
		}
		else {
			assertThat(status(post)).as(texto(post)).isEqualTo(201);
			assertThat(status(conectar)).isEqualTo(409);
			assertThat(corpo(conectar).get("detail").asString()).isEqualTo(DETAIL_409);
			assertThat(evo.chamadas("create")).as("o conectar-novo perdedor nao toca a Evolution").isEmpty();
		}
	}
}
