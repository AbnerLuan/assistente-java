package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/**
 * Spec A, D15b, CAA.33: uma condição vigente por grupo ({@code 409 condicao_sobreposta}, inclusive com duas criações ao mesmo tempo), grupos diferentes convivem, encerrar não apaga e o
 * cliente nunca recebe o tipo nem o motivo da condição. Desconto que zera o valor e valores fora da faixa dão 422.
 */
class CondicoesComerciaisTest extends BaseDaCobranca {

	private static final String MOTIVO_SENTINELA = "MOTIVO-INTERNO-SENTINELA-0001";

	private String condicoes(long cliente) {
		return "/api/equipe/clientes/" + cliente + "/assinatura/condicoes";
	}

	private org.springframework.test.web.servlet.MvcResult criar(long cliente, Object... campos) {
		return naEquipe("POST", condicoes(cliente), json(campos));
	}

	@Test
	void caa33_sobreposta_do_mesmo_grupo_da_409_e_de_outro_grupo_e_aceita() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-30");
		assertThat(status(criar(c.clienteId(), "tipo", "desconto_percentual", "valor", 1_000, "fim", "2026-12-31", "motivo", MOTIVO_SENTINELA))).isEqualTo(201);
		var segunda = criar(c.clienteId(), "tipo", "desconto_valor", "valor", 500, "motivo", "outro desconto");
		assertThat(status(segunda)).isEqualTo(409);
		assertThat(detalhe(segunda)).isEqualTo("condicao_sobreposta");
		assertThat(status(criar(c.clienteId(), "tipo", "desconto_valor", "valor", 500, "inicio", "2027-01-01", "motivo", "depois do primeiro")))
				.as("sem sobrepor no tempo").isEqualTo(201);
		assertThat(status(criar(c.clienteId(), "tipo", "preco_especial", "valor", 20_000, "motivo", "outro grupo"))).isEqualTo(201);
		assertThat(status(criar(c.clienteId(), "tipo", "teste_estendido", "fim", "2027-01-31", "motivo", "mais um mês"))).isEqualTo(201);
	}

	@Test
	void caa33_duas_criacoes_ao_mesmo_tempo_deixam_uma_so() throws Exception {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-30");
		var largada = new CountDownLatch(1);
		var executor = Executors.newFixedThreadPool(2);
		try {
			var a = executor.submit(() -> {
				largada.await();
				return status(criar(c.clienteId(), "tipo", "desconto_percentual", "valor", 500, "motivo", "primeira corrida"));
			});
			var b = executor.submit(() -> {
				largada.await();
				return status(criar(c.clienteId(), "tipo", "desconto_percentual", "valor", 700, "motivo", "segunda corrida"));
			});
			largada.countDown();
			assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(201, 409);
		}
		finally {
			executor.shutdownNow();
		}
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.condicao_comercial WHERE encerrada_em IS NULL")).isEqualTo(1);
	}

	@Test
	void caa33_encerrar_grava_membro_e_motivo_e_a_linha_continua_la() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-30");
		long id = corpo(criar(c.clienteId(), "tipo", "desconto_valor", "valor", 500, "motivo", MOTIVO_SENTINELA)).get("condicao").get("id").asLong();
		var r = naEquipe("POST", condicoes(c.clienteId()) + "/" + id + "/encerrar", json("motivo", "acabou o acordo"));
		assertThat(status(r)).isEqualTo(200);
		var linha = linhasNaCamada(
				"SELECT encerrada_por, motivo_do_encerramento, encerrada_em IS NOT NULL AS encerrada FROM equipe.condicao_comercial WHERE id = ?", id).get(0);
		assertThat(linha).containsEntry("encerrada_por", 1L).containsEntry("motivo_do_encerramento", "acabou o acordo").containsEntry("encerrada", true);
		assertThat(status(criar(c.clienteId(), "tipo", "desconto_valor", "valor", 700, "motivo", "novo desconto")))
				.as("depois de encerrada, o grupo está livre").isEqualTo(201);
		assertThat(status(naEquipe("POST", condicoes(c.clienteId()) + "/9999/encerrar", json("motivo", "não existe")))).isEqualTo(404);
	}

	@Test
	void caa33_o_cliente_nunca_recebe_tipo_nem_motivo_da_condicao() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		liberarDaTrocaDeSenha(c);
		assinar(c.clienteId(), "2026-12-30");
		assertThat(status(criar(c.clienteId(), "tipo", "desconto_percentual", "valor", 1_000, "fim", "2026-12-31", "motivo", MOTIVO_SENTINELA))).isEqualTo(201);
		var r = obter("/api/conta/cobranca", tokenDoUsuarioNoCliente(c.usuarioId()));
		assertThat(status(r)).isEqualTo(200);
		String texto = texto(r);
		assertThat(texto).doesNotContain(MOTIVO_SENTINELA).doesNotContain("desconto_percentual").doesNotContain("preco_especial")
				.doesNotContain("cortesia\":\"");
		assertThat(corpo(r).get("condicao_ate").asString()).as("o cliente vê só até quando vale").isEqualTo("2026-12-31");
		assertThat(corpo(r).get("valor_centavos").asLong()).isEqualTo(MENSAL * 90 / 100);
	}

	@Test
	void valores_e_datas_fora_da_faixa_dao_422_sem_gravar() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-30");
		List<String> ruins = List.of(json("tipo", "desconto_percentual", "valor", 0, "motivo", "abc"),
				json("tipo", "desconto_percentual", "valor", 10_000, "motivo", "abc"),
				json("tipo", "desconto_percentual", "valor", 10.5, "motivo", "abc"), json("tipo", "desconto_percentual", "motivo", "abc"),
				json("tipo", "desconto_valor", "valor", MENSAL, "motivo", "zera o valor"),
				json("tipo", "desconto_valor", "valor", MENSAL + 1, "motivo", "passa do valor"),
				json("tipo", "preco_especial", "valor", -1, "motivo", "abc"), json("tipo", "cortesia", "valor", 5, "motivo", "cortesia não tem valor"),
				json("tipo", "teste_estendido", "motivo", "sem fim"),
				json("tipo", "desconto_valor", "valor", 100, "inicio", "2026-12-10", "fim", "2026-12-01", "motivo", "fim antes"),
				json("tipo", "desconto_valor", "valor", 100, "inicio", "2026-02-30", "motivo", "data inválida"),
				json("tipo", "voucher", "valor", 100, "motivo", "abc"),
				json("tipo", "desconto_valor", "valor", "100", "motivo", "valor como texto"), json("tipo", "desconto_valor", "valor", 100, "motivo", "   "),
				json("tipo", "desconto_valor", "valor", 100, "motivo", "ab"));
		for (String corpo : ruins) {
			assertThat(status(naEquipe("POST", condicoes(c.clienteId()), corpo))).as(corpo).isEqualTo(422);
		}
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.condicao_comercial")).isZero();
		assertThat(status(naEquipe("POST", condicoes(c.clienteId()), json("tipo", "desconto_valor", "valor", 100, "motivo", "três")))).as("3 caracteres")
				.isEqualTo(201);
	}
}
