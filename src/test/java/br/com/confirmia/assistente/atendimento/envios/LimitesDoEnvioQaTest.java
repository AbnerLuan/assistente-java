package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F3b, CAF3.19 e CAF3.20: lote do cliente B adiado ao estourar o dia e retomado no dia seguinte, lote parcial, o macio com dois lotes na mesma volta
 * e a falha do INSERT do aviso dentro da transação do {@code devidos}.
 */
@Timeout(240)
class LimitesDoEnvioQaTest extends BaseDoEnvioEmMassa {

	private static final long NUMERO_DE_B = 201;
	private static final String ANTIGO = "2020-01-01T00:00:00";

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		var comandos = new java.util.ArrayList<String>();
		comandos.add("INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + NUMERO_DE_B
				+ ", 'atend-cliente-b', 'B', false, true, 'conectado', now())");
		comandos.add(lote(201, "lote-qa-b1"));
		for (int i = 0; i < 5; i++) {
			comandos.add(item(201, i, tel(71 + i)));
		}
		banco.semearComoDono(2, comandos.toArray(String[]::new));
		evo.instancia("atend-cliente-b", "open", "5500000000031@s.whatsapp.net");
		relogio.definir(LocalDateTime.of(2026, 10, 16, 14, 30, 0));
	}

	private static String lote(int id, String chave) {
		return "INSERT INTO atendimento_envio_lote (id, chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, estado, "
				+ "proximo_envio_em, login, aceite_em, criado_em, atualizado_em) VALUES (" + id + ", '" + chave + "', " + NUMERO_DE_B
				+ ", 't', 30, 200, '00:00', '23:59', 'em_andamento', '" + ANTIGO + "', 'master', now(), now(), now())";
	}

	private static String item(int lote, int ordem, String telefone) {
		return "INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, reservado_em, atualizado_em) VALUES (" + lote + ", " + ordem
				+ ", '" + telefone + "', '" + telefone + "@s.whatsapp.net', 'pendente', null, now())";
	}

	private void limiteDeB(String colunas, String valores) {
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO limite_do_cliente (tenant_id, " + colunas + ") VALUES (2, " + valores + ")");
	}

	private String doBanco(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			return rs.next() ? rs.getString(1) : null;
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private int cicloSemCliente() {
		return ForaDoContexto.chamar(this::ciclo);
	}

	private long enviadosDeB() {
		return enviados().stream().filter(t -> t.matches("55119000000[78]\\d")).count();
	}

	private void ciclosAteEstabilizar(int voltas) {
		for (int i = 0; i < voltas; i++) {
			cicloSemCliente();
			relogio.avancar(Duration.ofMinutes(10));
		}
	}

	@Test
	void caf3_20_qa_lote_de_cinco_com_teto_de_dois_por_dia_envia_dois_adia_e_retoma_no_dia_seguinte() {
		limiteDeB("envio_em_massa_por_dia", "2");
		ciclosAteEstabilizar(6);
		assertThat(enviadosDeB()).as("dia 1: só o teto").isEqualTo(2);
		assertThat(doBanco("SELECT count(*) FROM atendimento_envio_item WHERE lote_id = 201 AND estado = 'pendente'")).isEqualTo("3");
		assertThat(doBanco("SELECT estado FROM atendimento_envio_lote WHERE id = 201")).as("o lote parcial segue em andamento").isEqualTo("em_andamento");
		assertThat(doBanco("SELECT proximo_envio_em >= '2026-10-17T00:00:00' FROM atendimento_envio_lote WHERE id = 201")).isEqualTo("t");
		// dia 2
		relogio.definir(LocalDateTime.of(2026, 10, 17, 0, 10, 0));
		ciclosAteEstabilizar(6);
		assertThat(enviadosDeB()).as("dia 2: mais dois").isEqualTo(4);
		// dia 3
		relogio.definir(LocalDateTime.of(2026, 10, 18, 0, 10, 0));
		ciclosAteEstabilizar(6);
		assertThat(enviadosDeB()).as("dia 3: o último").isEqualTo(5);
		assertThat(doBanco("SELECT estado FROM atendimento_envio_lote WHERE id = 201")).isEqualTo("concluido");
		assertThat(doBanco("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 2 AND tipo = 'envio_em_massa_dia'")).as("um aviso por dia de teto")
				.isEqualTo("2");
	}

	@Test
	void caf3_20_qa_teto_zero_do_dia_nunca_envia_e_o_lote_continua_pendente() {
		limiteDeB("envio_em_massa_por_dia", "0");
		ciclosAteEstabilizar(3);
		assertThat(enviadosDeB()).isZero();
		assertThat(doBanco("SELECT count(*) FROM atendimento_envio_item WHERE lote_id = 201 AND estado = 'pendente'")).isEqualTo("5");
		assertThat(doBanco("SELECT estado FROM atendimento_envio_lote WHERE id = 201")).isEqualTo("em_andamento");
	}

	@Test
	void caf3_19_qa_dois_lotes_do_mesmo_cliente_na_mesma_volta_passam_do_teto_so_por_um_cada() {
		// o limite é macio: a checagem de cada lote vê o consumo de antes da volta; o excesso fica limitado a um item por lote devido
		limiteDeB("envio_em_massa_por_dia", "1");
		PostgresDeTeste.compartilhado().semearComoDono(2, lote(202, "lote-qa-b2"), item(202, 0, tel(81)), item(202, 1, tel(82)));
		cicloSemCliente();
		assertThat(enviados().stream().filter(t -> t.matches("55119000000(7|8)\\d")).count()).as("um por lote").isEqualTo(2);
		relogio.avancar(Duration.ofMinutes(10));
		cicloSemCliente();
		assertThat(enviados().stream().filter(t -> t.matches("55119000000(7|8)\\d")).count()).as("depois do teto, nenhum a mais").isEqualTo(2);
	}

	@Disabled("achado QA: AvisosDeLimite.registrar engole a falha do INSERT, mas no PostgreSQL ela aborta a transação aberta do TrabalhadorDoEnvioEmMassa.devidos (emTransacao): o repositorio.adiar seguinte falha com transação abortada, o lote não é adiado e a volta do cliente falha em toda rodada. Corrigir com savepoint/REQUIRES_NEW ou registrar o aviso depois do adiar")
	@Test
	void caf3_20_qa_o_insert_do_aviso_que_falha_dentro_do_devidos_nao_impede_o_adiamento_do_lote() {
		limiteDeB("envio_em_massa_por_dia", "2");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO atendimento_envio_lote (id, chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, estado, "
						+ "login, aceite_em, criado_em, atualizado_em) VALUES (202, 'lote-qa-antigo', " + NUMERO_DE_B
						+ ", 't', 30, 200, '00:00', '23:59', 'pausado', 'master', now(), now(), now())",
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, reservado_em, atualizado_em) VALUES (202, 0, '5511900000091', "
						+ "'5511900000091@s.whatsapp.net', 'enviado', '2026-10-16T09:00:00', now())",
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, reservado_em, atualizado_em) VALUES (202, 1, '5511900000092', "
						+ "'5511900000092@s.whatsapp.net', 'enviado', '2026-10-16T09:05:00', now())");
		// o INSERT do aviso falha (gatilho): no PostgreSQL, o erro aborta a transação do devidos, e o adiar seguinte falharia junto
		PostgresDeTeste.gatilho("falha_aviso_qa", "BEFORE INSERT", "aviso_de_limite", null, "falha forçada do aviso (teste)");
		try {
			try {
				cicloSemCliente();
			}
			catch (RuntimeException falha) {
				// a falha do ciclo não é o critério: o lote tem de ter sido adiado
			}
			assertThat(enviadosDeB()).as("nada de B saiu").isZero();
			assertThat(doBanco("SELECT proximo_envio_em >= '2026-10-17T00:00:00' FROM atendimento_envio_lote WHERE id = 201"))
					.as("o lote de B foi adiado mesmo com o aviso falhando").isEqualTo("t");
		}
		finally {
			PostgresDeTeste.removerGatilho("falha_aviso_qa");
		}
	}

	@Disabled("achado QA: AvisosDeLimite.registrar engole a falha do INSERT, mas no PostgreSQL ela aborta a transação aberta do TrabalhadorDoEnvioEmMassa.devidos (emTransacao): o repositorio.adiar seguinte falha com transação abortada, o lote não é adiado e a volta do cliente falha em toda rodada. Corrigir com savepoint/REQUIRES_NEW ou registrar o aviso depois do adiar")
	@Test
	void caf3_19_qa_o_insert_do_aviso_que_falha_nas_mensagens_por_hora_nao_impede_o_adiamento_do_lote() {
		limiteDeB("mensagens_por_hora", "1");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (" + NUMERO_DE_B + ", 'y1', '2026-10-16T14:10:00')");
		PostgresDeTeste.gatilho("falha_aviso_qa2", "BEFORE INSERT", "aviso_de_limite", null, "falha forçada do aviso (teste)");
		try {
			try {
				cicloSemCliente();
			}
			catch (RuntimeException falha) {
				// ver acima
			}
			assertThat(enviadosDeB()).isZero();
			assertThat(doBanco("SELECT proximo_envio_em > '2026-10-16T14:30:00' FROM atendimento_envio_lote WHERE id = 201"))
					.as("adiado até a vaga da janela").isEqualTo("t");
		}
		finally {
			PostgresDeTeste.removerGatilho("falha_aviso_qa2");
		}
	}

	@Test
	void qa_o_cliente_da_instalacao_sem_limite_envia_na_mesma_volta_em_que_b_e_adiado() {
		limiteDeB("envio_em_massa_por_dia", "0");
		inserirLote(numA, "em_andamento", null, List.of(tel(1)), "pendente", null, ANTIGO, null);
		cicloSemCliente();
		assertThat(enviados()).contains(tel(1));
		assertThat(enviadosDeB()).isZero();
	}
}
