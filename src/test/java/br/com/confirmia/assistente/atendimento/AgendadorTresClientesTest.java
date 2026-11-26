package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAF3.2, a divisão justa das vagas (spec F3a, D6) com três clientes, todos com fila permanente, e duas vagas: ao longo das voltas nenhum cliente fica
 * sem vaga por mais de {@code ⌈clientes / concorrência⌉} = 2 voltas seguidas, e cada um tem vaga já nas duas primeiras.
 */
@TestPropertySource(properties = "assistente.atendimento.concorrencia=2")
@Timeout(300)
class AgendadorTresClientesTest extends BaseDoAgendador {

	private static final int POR_CLIENTE = 6;

	@BeforeEach
	void semearFilas() {
		var banco = PostgresDeTeste.compartilhado();
		for (long cliente = 2; cliente <= 3; cliente++) {
			long numero = cliente * 100;
			banco.semearComoDono(cliente, "INSERT INTO cliente (id, nome) VALUES (" + cliente + ", 'C" + cliente + "')");
			banco.semearComoDono(cliente,
					"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + numero + ", 'atend-c" + cliente
							+ "', 'N', false, true, 'conectado', now())",
					"INSERT INTO atendimento_config (numero_id, modo, atualizado_em) VALUES (" + numero + ", 'sombra', now())");
			for (int i = 0; i < POR_CLIENTE; i++) {
				long conversa = numero * 10 + i;
				banco.semearComoDono(cliente,
						"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (" + conversa
								+ ", " + numero + ", '55429999" + cliente + "00" + i + SUFIXO + "', 'c', 'individual', 'MODULO', 'atendimento', true, now())",
						"INSERT INTO atendimento_conversa (conversa_id, estado, responder_em, atualizado_em) VALUES (" + conversa
								+ ", 'ia', '2026-10-16T14:30:00', now())",
						"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + conversa + ", '55429999" + cliente + "00" + i + SUFIXO
								+ "', 'user', 'oi', '2026-10-16T14:29:00')");
			}
		}
		ligarSombra();
		for (int i = 0; i < POR_CLIENTE; i++) {
			clienteEm("atend-a", numA, "55429999100" + i + SUFIXO, "oi");
		}
		vencer();
	}

	@Test
	void caf3_2_com_tres_clientes_e_duas_vagas_nenhum_espera_mais_de_duas_voltas() {
		var servidosPorVolta = new ArrayList<TreeSet<String>>();
		long ultimoPedido = 0;
		for (int volta = 0; volta < 9; volta++) {
			List<Thread> criadas = ForaDoContexto.chamar(agendador::ciclo);
			assertThat(criadas).as("volta " + volta).hasSize(2);
			esperar(criadas);
			var servidos = new TreeSet<String>();
			for (String linha : doBanco("SELECT string_agg(DISTINCT tenant_id::text, ',') FROM atendimento_pedido WHERE id > " + ultimoPedido).split(",")) {
				servidos.add(linha);
			}
			servidosPorVolta.add(servidos);
			ultimoPedido = Long.parseLong(doBanco("SELECT max(id) FROM atendimento_pedido"));
		}
		for (String cliente : List.of("1", "2", "3")) {
			int semVaga = 0;
			for (int volta = 0; volta < servidosPorVolta.size(); volta++) {
				semVaga = servidosPorVolta.get(volta).contains(cliente) ? 0 : semVaga + 1;
				assertThat(semVaga).as("cliente " + cliente + " sem vaga na volta " + volta + ": " + servidosPorVolta).isLessThanOrEqualTo(2);
			}
			assertThat(servidosPorVolta.subList(0, 2).stream().anyMatch(s -> s.contains(cliente))).as("cliente " + cliente + " nas duas primeiras voltas")
					.isTrue();
		}
	}

	private String doBanco(String sql) {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			String valor = rs.getString(1);
			return valor == null ? "0" : valor;
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}
}
