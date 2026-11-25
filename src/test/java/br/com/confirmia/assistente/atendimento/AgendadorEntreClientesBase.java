package br.com.confirmia.assistente.atendimento;

import java.sql.Connection;
import java.sql.SQLException;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** O cliente B das divisões de vagas do agendador (spec F3, F3a, D6): um número, uma conversa vencida logo depois das de A. */
abstract class AgendadorEntreClientesBase extends BaseDoAgendador {

	protected static final long CONVERSA_DE_B = 201;
	private static final long NUMERO_DE_B = 201;

	protected void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + NUMERO_DE_B
						+ ", 'atend-cliente-b', 'B', false, true, 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, atualizado_em) VALUES (" + NUMERO_DE_B + ", 'sombra', now())",
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (" + CONVERSA_DE_B
						+ ", " + NUMERO_DE_B + ", '" + CLI + "', 'B', 'individual', 'MODULO', 'atendimento', true, now())",
				// vence logo depois das de A (que vencem 9 s depois do relógio de teste): numa fila só ela ficaria atrás de todas as de A
				"INSERT INTO atendimento_conversa (conversa_id, estado, responder_em, atualizado_em) VALUES (" + CONVERSA_DE_B
						+ ", 'ia', '2026-10-16T14:30:09', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + CONVERSA_DE_B + ", '" + CLI + "', 'user', 'oi de B', "
						+ "'2026-10-16T14:30:00')");
	}

	protected String doBanco(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}
}
