package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAF3.6 e CAF3.13 (spec F3, F3a, D6), o envio em massa com dois clientes: com um lote em andamento e vencido em A (o da instalação) e outro em B, uma
 * volta do trabalhador (chamada numa thread sem cliente, como o laço) envia um item de cada lote, cada um no seu cliente; as threads dos dois saem
 * antes de qualquer espera (um envio de A preso no servidor falso da Evolution não impede o item de B na mesma volta); os itens vencidos e os números
 * desconectados de B também são tratados. A falha forçada só em A não impede o B.
 */
@Timeout(240)
@ExtendWith(OutputCaptureExtension.class)
class TarefasDoEnvioEntreClientesTest extends BaseDoEnvioEmMassa {

	private static final long NUMERO_DE_B = 201;
	private static final long NUMERO_DESCONECTADO_DE_B = 202;
	private static final String ANTIGO = "2020-01-01T00:00:00";
	private static final String TEL_B1 = "5511900000071";
	private static final String TEL_B2 = "5511900000072";
	private static final String TEL_B3 = "5511900000073";

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + NUMERO_DE_B
						+ ", 'atend-cliente-b', 'B', false, true, 'conectado', now())",
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + NUMERO_DESCONECTADO_DE_B
						+ ", 'atend-cliente-b2', 'B2', false, true, 'desconectado', now())",
				"INSERT INTO atendimento_envio_lote (id, chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, estado, "
						+ "proximo_envio_em, login, aceite_em, criado_em, atualizado_em) VALUES (201, 'lote-de-b', " + NUMERO_DE_B
						+ ", 't', 30, 200, '00:00', '23:59', 'em_andamento', '" + ANTIGO + "', 'master', now(), now(), now())",
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, reservado_em, atualizado_em) VALUES (201, 0, '" + TEL_B1 + "', '"
						+ TEL_B1 + "@s.whatsapp.net', 'pendente', null, now())",
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, reservado_em, atualizado_em) VALUES (201, 1, '" + TEL_B2 + "', '"
						+ TEL_B2 + "@s.whatsapp.net', 'enviando', '" + ANTIGO + "', now())",
				// o lote de um número desconectado de B: o trabalhador o pausa
				"INSERT INTO atendimento_envio_lote (id, chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, estado, "
						+ "proximo_envio_em, login, aceite_em, criado_em, atualizado_em) VALUES (202, 'lote-de-b2', " + NUMERO_DESCONECTADO_DE_B
						+ ", 't', 30, 200, '00:00', '23:59', 'em_andamento', '" + ANTIGO + "', 'master', now(), now(), now())",
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, reservado_em, atualizado_em) VALUES (202, 0, '" + TEL_B3 + "', '"
						+ TEL_B3 + "@s.whatsapp.net', 'pendente', null, now())");
		evo.instancia("atend-cliente-b", "open", "5500000000031@s.whatsapp.net");
		// Spec O5: B só envia em massa porque a equipe liberou a função para ele
		liberarEnvioEmMassa(2);
	}

	private String doBanco(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private int cicloSemCliente() {
		return ForaDoContexto.chamar(this::ciclo);
	}

	@Test
	void caf3_6_uma_volta_envia_um_item_de_cada_lote_cada_um_no_seu_cliente_e_trata_os_vencidos_e_os_desconectados_de_b() {
		relogio.definir(LocalDateTime.of(2026, 10, 16, 14, 30, 0));
		long loteDeA = inserirLote(numA, "em_andamento", null, List.of(tel(1), tel(2)), "pendente", null, ANTIGO, null);
		assertThat(cicloSemCliente()).as("os lotes devidos: o de A e o de B (o desconectado foi pausado)").isEqualTo(2);
		assertThat(enviados()).containsExactlyInAnyOrder(tel(1), TEL_B1);
		assertThat(instanciasDosEnvios()).containsExactlyInAnyOrder("atend-a", "atend-cliente-b");
		assertThat(doBanco(
				"SELECT string_agg(telefone || ':' || tenant_id || ':' || estado, ',' ORDER BY telefone) FROM atendimento_envio_item WHERE estado <> 'pendente'"))
				.isEqualTo(tel(1) + ":1:enviado," + TEL_B1 + ":2:enviado," + TEL_B2 + ":2:incerto");
		assertThat(doBanco("SELECT estado FROM atendimento_envio_lote WHERE id = 202")).as("o lote do número desconectado de B foi pausado")
				.isEqualTo("pausado");
		assertThat(doBanco("SELECT string_agg(DISTINCT tenant_id::text, ',') FROM mensagem_enviada")).as("o registro do envio no cliente certo")
				.isEqualTo("1,2");
		assertThat(estados(loteDeA)).containsExactly("enviado", "pendente");
	}

	@Test
	void caf3_6_um_envio_de_a_preso_no_servidor_falso_nao_impede_o_item_de_b_na_mesma_volta() throws Exception {
		relogio.definir(LocalDateTime.of(2026, 10, 16, 14, 30, 0));
		inserirLote(numA, "em_andamento", null, List.of(tel(1)), "pendente", null, ANTIGO, null);
		var chegouEmA = new CountDownLatch(1);
		var soltarA = new CountDownLatch(1);
		evo.aoReceber("sendtext", pedido -> {
			if (pedido.corpo().contains(tel(1))) {
				chegouEmA.countDown();
				try {
					soltarA.await(60, TimeUnit.SECONDS);
				}
				catch (InterruptedException interrompido) {
					Thread.currentThread().interrupt();
				}
			}
		});
		var volta = emThread(this::cicloSemCliente);
		try {
			assertThat(chegouEmA.await(20, TimeUnit.SECONDS)).as("o envio de A chegou e está preso").isTrue();
			esperarAte(() -> enviados().contains(TEL_B1), 20);
			assertThat(enviados()).as("o item de B saiu com o de A ainda preso").contains(TEL_B1);
		}
		finally {
			soltarA.countDown();
		}
		assertThat(volta.get(60, TimeUnit.SECONDS)).isEqualTo(2);
		assertThat(enviados()).contains(tel(1), TEL_B1);
	}

	@Test
	void caf3_13_a_falha_do_cliente_a_no_envio_em_massa_nao_impede_o_b_e_a_volta_seguinte_trata_a(CapturedOutput saida) {
		relogio.definir(LocalDateTime.of(2026, 10, 16, 14, 30, 0));
		long loteDeA = inserirLote(numA, "em_andamento", null, List.of(tel(1)), "pendente", null, ANTIGO, null);
		// quem toma o lote de A (escreve proximo_envio_em) lança: a leitura dos lotes devidos de A falha dentro do percurso
		PostgresDeTeste.gatilho("falha_envio_a", "BEFORE UPDATE", "atendimento_envio_lote", "NEW.tenant_id = 1", "falha forçada no cliente 1");
		cicloSemCliente();
		assertThat(enviados()).as("B tratado na mesma volta").contains(TEL_B1).doesNotContain(tel(1));
		assertThat(saida.getAll()).contains("Tarefa envio em massa: falha no cliente 1").doesNotContain("falha forçada no cliente");
		PostgresDeTeste.removerGatilho("falha_envio_a");
		relogio.avancar(java.time.Duration.ofSeconds(300));
		cicloSemCliente();
		assertThat(enviados()).as("sem a falha, A é tratado na volta seguinte").contains(tel(1));
		assertThat(estados(loteDeA)).containsExactly("enviado");
	}

	@Test
	void cao5_2_a_funcao_desligada_pausa_o_lote_do_cliente_sem_enviar_e_ligar_de_novo_deixa_retomar() {
		relogio.definir(LocalDateTime.of(2026, 10, 16, 14, 30, 0));
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(3, "INSERT INTO cliente (id, nome) VALUES (3, 'C')");
		banco.semearComoDono(3,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (301, 'atend-cliente-c', 'C', false, true, 'conectado', now())",
				"INSERT INTO atendimento_envio_lote (id, chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, estado, "
						+ "proximo_envio_em, login, aceite_em, criado_em, atualizado_em) VALUES (301, 'lote-de-c', 301, 't', 30, 200, '00:00', '23:59', 'em_andamento', '"
						+ ANTIGO + "', 'master', now(), now(), now())",
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, reservado_em, atualizado_em) VALUES (301, 0, '5511900000081', "
						+ "'5511900000081@s.whatsapp.net', 'pendente', null, now())");
		evo.instancia("atend-cliente-c", "open", "5500000000032@s.whatsapp.net");
		cicloSemCliente();
		assertThat(doBanco("SELECT estado || ':' || coalesce(pausa_motivo, '-') FROM atendimento_envio_lote WHERE id = 301"))
				.isEqualTo("pausado:funcao_desligada");
		assertThat(enviados()).as("nada de C saiu; o B, liberado, enviou").doesNotContain("5511900000081").contains(TEL_B1);
		assertThat(doBanco("SELECT estado FROM atendimento_envio_item WHERE lote_id = 301")).as("nenhum item é perdido").isEqualTo("pendente");
	}
}
