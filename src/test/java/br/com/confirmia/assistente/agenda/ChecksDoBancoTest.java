package br.com.confirmia.assistente.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** CAG1.12 (banco): o mesmo valor inválido, por SQL direto, é recusado pelo CHECK ou pela chave estrangeira. */
class ChecksDoBancoTest {

	private static DataSource app;

	@BeforeAll
	static void preparar() {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		banco.semearComoDono(1, "INSERT INTO agenda (id, nome, fuso, criado_em, atualizado_em) VALUES (1, 'A', 'America/Sao_Paulo', now(), now())",
				"INSERT INTO agenda (id, nome, fuso, criado_em, atualizado_em) VALUES (2, 'B', 'America/Sao_Paulo', now(), now())",
				"INSERT INTO agenda_recurso (id, agenda_id, tipo, nome) VALUES (1, 1, 'profissional', 'Carla')",
				"INSERT INTO agenda_recurso (id, agenda_id, tipo, nome) VALUES (2, 2, 'sala', 'Sala')",
				"INSERT INTO agenda_servico (id, agenda_id, nome, duracao_min) VALUES (1, 1, 'Corte', 60)",
				"SELECT setval(pg_get_serial_sequence('agenda', 'id'), 1000)", "SELECT setval(pg_get_serial_sequence('agenda_recurso', 'id'), 1000)",
				"SELECT setval(pg_get_serial_sequence('agenda_servico', 'id'), 1000)");
		app = banco.comoAppDoCliente(1);
	}

	private static String sqlState(String comando) {
		try (Connection c = app.getConnection(); Statement s = c.createStatement()) {
			s.execute(comando);
			return "ACEITO";
		}
		catch (SQLException erro) {
			return erro.getSQLState();
		}
	}

	private static String agenda(String coluna, String valor) {
		return "INSERT INTO agenda (nome, fuso, criado_em, atualizado_em, " + coluna + ") VALUES ('X', 'America/Sao_Paulo', now(), now(), " + valor + ")";
	}

	private static String servico(String colunas, String valores) {
		return "INSERT INTO agenda_servico (agenda_id, nome, " + colunas + ") VALUES (1, 'S', " + valores + ")";
	}

	private static String compromisso(String colunas, String valores) {
		return "INSERT INTO agenda_compromisso (agenda_id, contato_nome, situacao, origem, criado_em, atualizado_em, " + colunas
				+ ") VALUES (1, 'Ana', 'marcado', 'painel', now(), now(), "
				+ valores + ")";
	}

	@Test
	void cag1_12_o_banco_recusa_os_valores_invalidos_do_modelo() {
		var casos = new LinkedHashMap<String, String>();
		casos.put("nome vazio", "INSERT INTO agenda (nome, fuso, criado_em, atualizado_em) VALUES ('', 'America/Sao_Paulo', now(), now())");
		casos.put("nome longo",
				"INSERT INTO agenda (nome, fuso, criado_em, atualizado_em) VALUES ('" + "x".repeat(61) + "', 'America/Sao_Paulo', now(), now())");
		casos.put("passo fora da lista", agenda("passo_min", "25"));
		casos.put("confirmacao_hora malformada", agenda("confirmacao_hora", "'25:00'"));
		casos.put("confirmacao_hora sem zero", agenda("confirmacao_hora", "'9:00'"));
		casos.put("ofertas fora", agenda("ofertas", "5"));
		casos.put("horizonte fora", agenda("horizonte_dias", "91"));
		casos.put("modo_ia inválido", agenda("modo_ia", "'tanto-faz'"));
		casos.put("expediente não objeto", agenda("expediente_json", "'[]'::jsonb"));
		casos.put("pendente_validade_min baixo", agenda("pendente_validade_min", "4"));
		casos.put("duração fora de 5-480", servico("duracao_min", "481"));
		casos.put("duração menor que 5", servico("duracao_min", "4"));
		casos.put("pausa sem o par", servico("duracao_min, pausa_inicio_min", "60, 20"));
		casos.put("pausa fora da duração", servico("duracao_min, pausa_inicio_min, pausa_min", "60, 30, 30"));
		casos.put("pausa começando antes de 5 min", servico("duracao_min, pausa_inicio_min, pausa_min", "60, 4, 10"));
		casos.put("pausa curta", servico("duracao_min, pausa_inicio_min, pausa_min", "60, 10, 4"));
		casos.put("intervalo depois grande", servico("duracao_min, intervalo_depois_min", "60, 121"));
		casos.put("serviço e recurso de agendas diferentes", "INSERT INTO agenda_servico_recurso (agenda_id, servico_id, recurso_id) VALUES (1, 1, 2)");
		casos.put("compromisso sem serviço e sem título", compromisso("inicio, fim, titulo", "'2026-12-10T10:00Z', '2026-12-10T11:00Z', ''"));
		casos.put("fim igual ao início", compromisso("inicio, fim, servico_id", "'2026-12-10T10:00Z', '2026-12-10T10:00Z', 1"));
		casos.put("fim antes do início", compromisso("inicio, fim, servico_id", "'2026-12-10T10:00Z', '2026-12-10T09:00Z', 1"));
		casos.put("telefone curto", compromisso("inicio, fim, servico_id, contato_telefone", "'2026-12-10T10:00Z', '2026-12-10T11:00Z', 1, '1234'"));
		casos.put("telefone com letra",
				compromisso("inicio, fim, servico_id, contato_telefone", "'2026-12-10T10:00Z', '2026-12-10T11:00Z', 1, '55419999abcd'"));
		casos.put("pendente sem pendente_ate",
				"INSERT INTO agenda_compromisso (agenda_id, servico_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) "
						+ "VALUES (1, 1, 'Ana', '2026-12-10T10:00Z', '2026-12-10T11:00Z', 'pendente', 'painel', now(), now())");
		casos.put("marcado com pendente_ate", compromisso("inicio, fim, servico_id, pendente_ate", "'2026-12-10T10:00Z', '2026-12-10T11:00Z', 1, now()"));
		casos.put("encaixe da IA",
				"INSERT INTO agenda_compromisso (agenda_id, servico_id, contato_nome, inicio, fim, situacao, origem, encaixe, criado_em, atualizado_em) "
						+ "VALUES (1, 1, 'Ana', '2026-12-10T10:00Z', '2026-12-10T11:00Z', 'marcado', 'ia', true, now(), now())");
		casos.put("situação inválida",
				"INSERT INTO agenda_compromisso (agenda_id, servico_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) "
						+ "VALUES (1, 1, 'Ana', '2026-12-10T10:00Z', '2026-12-10T11:00Z', 'expirado', 'painel', now(), now())");
		casos.put("serviço de outra agenda no compromisso",
				"INSERT INTO agenda_compromisso (agenda_id, servico_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) "
						+ "VALUES (2, 1, 'Ana', '2026-12-10T10:00Z', '2026-12-10T11:00Z', 'marcado', 'painel', now(), now())");
		casos.put("bloqueio com período vazio",
				"INSERT INTO agenda_bloqueio (agenda_id, periodo, origem, criado_em) VALUES (1, 'empty'::tstzrange, 'painel', now())");
		casos.put("bloqueio com período aberto",
				"INSERT INTO agenda_bloqueio (agenda_id, periodo, origem, criado_em) VALUES (1, tstzrange('2026-12-10T10:00Z', NULL), 'painel', now())");
		casos.put("bloqueio de recurso de outra agenda", "INSERT INTO agenda_bloqueio (agenda_id, recurso_id, periodo, origem, criado_em) "
				+ "VALUES (1, 2, tstzrange('2026-12-10T10:00Z', '2026-12-10T11:00Z'), 'painel', now())");
		casos.put("evento de tipo desconhecido", "INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (1, 'x', 'ia', now())");
		var aceitos = new LinkedHashMap<String, String>();
		for (Map.Entry<String, String> caso : casos.entrySet()) {
			String estado = sqlState(caso.getValue());
			if (!"23514".equals(estado) && !"23503".equals(estado)) {
				aceitos.put(caso.getKey(), estado);
			}
		}
		assertThat(aceitos).as("casos que o banco deveria recusar por CHECK (23514) ou chave estrangeira (23503)").isEmpty();
	}

	@Test
	void os_valores_validos_nos_limites_sao_aceitos() {
		assertThat(sqlState(servico("duracao_min, pausa_inicio_min, pausa_min", "60, 5, 50"))).as("pausa de 5 a 55").isEqualTo("ACEITO");
		assertThat(sqlState(servico("duracao_min", "480"))).isEqualTo("ACEITO");
		assertThat(sqlState(agenda("confirmacao_hora", "'09:05'"))).isEqualTo("ACEITO");
	}
}
