package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agentes.DisparoDeLembretes;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAF2.17 (spec F2, F2b, D14), os lembretes do PESSOAL: com um lembrete vencido no cliente A (o da instalação) e outro no cliente B, uma volta do
 * disparo envia só o de A (pela Evolution falsa) e o de B fica como estava, sem ser lido nem alterado (o de B fica para a F3).
 */
@Timeout(120)
class TarefasDeLembretesEntreClientesTest extends BaseDoTratador {

	@Autowired
	private DisparoDeLembretes lembretes;

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (301, 'cliente-b', 'B', false, true, 'conectado', now())",
				"INSERT INTO conversa (id, numero_id, jid, tipo_jid, autorizada, criada_em) VALUES (301, 301, '" + CLIENTE + "', 'individual', true, now())",
				"INSERT INTO lembrete (id, conversa_id, jid, texto, disparar_em) VALUES (301, 301, '" + CLIENTE + "', 'lembrete de B', '2020-01-01T00:00:00')");
	}

	private String deB(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void caf2_17_uma_volta_dos_lembretes_envia_so_o_de_a_e_nao_toca_no_de_b() {
		long c = autorizada(CLIENTE);
		long l = semearLembrete(c, "lembrete de A", agoraMais(-60));
		var antes = deB("SELECT to_jsonb(l)::text FROM lembrete l WHERE tenant_id = 2");
		lembretes.verificarUmaVez();
		assertThat(textosEnviados()).containsExactly("⏰ Lembrete: lembrete de A");
		assertThat(jdbc.sql("SELECT disparado_em IS NOT NULL FROM lembrete WHERE id = ?").param(l).query(Boolean.class).single()).isTrue();
		assertThat(deB("SELECT to_jsonb(l)::text FROM lembrete l WHERE tenant_id = 2")).as("o lembrete de B segue como estava").isEqualTo(antes);
		assertThat(deB("SELECT count(*) FROM mensagem_enviada WHERE tenant_id = 2")).isEqualTo("0");
	}
}
