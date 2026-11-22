package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Spec 18b, D11 (CA18.15): o {@code POST /api/conversas} e atomico (a leitura "ja existe?" e o upsert numa transacao
 * {@code BEGIN IMMEDIATE}, como o {@code db.transacao} do Python). O gancho de teste {@code GanchoDoCadastro} e chamado depois da
 * leitura e antes do upsert, na thread do POST: e onde um webhook do mesmo jid gravaria. O {@code DELETE} concorrente roda em
 * {@code @RepeatedTest(50)}.
 *
 * <p>
 * Interface de producao esperada: {@code conversas/GanchoDoCadastro#aposALeitura(long numeroId, String jid)}, bean opcional que o
 * {@code RepositorioDeConversas#cadastrar} chama dentro da transacao.
 */
@Timeout(120)
@Import(CadastroAtomicoTest.Ganchos.class)
class CadastroAtomicoTest extends BaseDeConversas {

	static volatile BiConsumer<Long, String> acao = (n, j) -> {
	};
	static final AtomicInteger CHAMADAS = new AtomicInteger();
	static final List<Boolean> EM_TRANSACAO = Collections.synchronizedList(new ArrayList<>());

	@TestConfiguration
	static class Ganchos {
		@Bean
		GanchoDoCadastro ganchoDeTeste() {
			return (numeroId, jid) -> {
				CHAMADAS.incrementAndGet();
				EM_TRANSACAO.add(TransactionSynchronizationManager.isActualTransactionActive());
				acao.accept(numeroId, jid);
			};
		}
	}

	@AfterEach
	void limparOGancho() {
		acao = (n, j) -> {
		};
		CHAMADAS.set(0);
		EM_TRANSACAO.clear();
	}

	private MvcResult cadastrar(String jid) {
		return post("/api/conversas", tokenDoDono(), corpoDeConversa(jid));
	}

	@Test
	void ca18_15_webhook_do_mesmo_jid_gravando_entre_a_leitura_e_o_upsert_da_200_e_nao_201() {
		acao = (numeroId, jid) -> novaConversa(numeroId, jid, 0);
		var r = cadastrar(JID_A);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(CHAMADAS.get()).as("o gancho entre a leitura e o upsert foi chamado").isEqualTo(1);
		assertThat(contarConversas()).isEqualTo(1);
		var c = ok(r, 200);
		assertThat(conversaNoBanco(c.get("id").asLong())).containsEntry("autorizada", 1L);
	}

	@Test
	void ca18_15_o_gancho_roda_dentro_da_transacao_do_cadastro() {
		cadastrar(JID_A);
		assertThat(CHAMADAS.get()).isEqualTo(1);
		assertThat(EM_TRANSACAO).containsExactly(true);
	}

	@Test
	void ca18_15_jid_novo_sem_concorrencia_continua_201_e_o_repetido_200() {
		assertThat(status(cadastrar(JID_A))).isEqualTo(201);
		assertThat(status(cadastrar(JID_A))).isEqualTo(200);
		assertThat(contarConversas()).isEqualTo(1);
	}

	@Test
	void ca18_15_delete_no_meio_entre_a_leitura_e_o_upsert_nunca_da_500() {
		long existente = novaConversa(n1, JID_A, 1);
		acao = (numeroId, jid) -> sql("DELETE FROM conversa WHERE id = ?", existente);
		var r = cadastrar(JID_A);
		assertThat(status(r)).as(texto(r)).isIn(200, 201);
		assertThat(contarConversas()).isEqualTo(1);
	}

	@RepeatedTest(50)
	void ca18_15_post_e_delete_concorrentes_nunca_dao_500() throws Exception {
		long id = novaConversa(n1, JID_A, 1);
		var largada = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(2);
		try {
			Future<MvcResult> post = pool.submit(() -> {
				largada.await();
				return cadastrar(JID_A);
			});
			Future<MvcResult> delete = pool.submit(() -> {
				largada.await();
				return semCorpo("DELETE", url(id), tokenDoDono());
			});
			largada.countDown();
			// 404: o DELETE venceu entre o upsert e a leitura do detalhe (igual ao Python); o que a D11 proibe e o 500
			assertThat(status(post.get())).isIn(200, 201, 404);
			assertThat(status(delete.get())).isIn(200, 204, 404);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(contarConversas()).isBetween(0L, 1L);
	}
}
