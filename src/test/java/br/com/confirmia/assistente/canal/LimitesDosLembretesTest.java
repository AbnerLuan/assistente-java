package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agentes.DisparoDeLembretes;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAF3.19 (lembrete), CAF3.22 e CAF3.23 (spec F3, F3b, D14), PESSOAL: o cliente B no teto de mensagens por hora não dispara o lembrete (fica
 * pendente, nunca cancelado) e o aviso da hora é gravado; o cliente da instalação (A), sem limite, dispara na mesma volta; com a janela aberta, B
 * dispara. O custo do mês estourado só registra: o turno do PESSOAL responde e o aviso é gravado.
 */
@Timeout(120)
class LimitesDosLembretesTest extends BaseDoTratador {

	@Autowired
	private DisparoDeLembretes lembretes;

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (301, 'cliente-b', 'B', false, true, 'conectado', now())",
				"INSERT INTO conversa (id, numero_id, jid, tipo_jid, autorizada, criada_em) VALUES (301, 301, '" + CLIENTE + "', 'individual', true, now())",
				"INSERT INTO lembrete (id, conversa_id, jid, texto, disparar_em) VALUES (301, 301, '" + CLIENTE + "', 'lembrete de B', '" + agoraMais(-60)
						+ "')");
		evo.instancia("cliente-b", "open", null);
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

	@Test
	void caf3_19_b_no_teto_de_mensagens_por_hora_nao_dispara_o_lembrete_que_fica_pendente_e_a_dispara() {
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora) VALUES (2, 2)",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (301, 'x1', '" + agoraMais(-1200) + "')",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (301, 'x2', '" + agoraMais(-600) + "')");
		long c = autorizada(CLIENTE);
		semearLembrete(c, "lembrete de A", agoraMais(-60));
		ForaDoContexto.executar(lembretes::verificarUmaVez);
		assertThat(textosEnviados()).as("só o de A saiu").containsExactly("⏰ Lembrete: lembrete de A");
		assertThat(doBanco("SELECT (disparado_em IS NULL AND NOT cancelado)::text FROM lembrete WHERE id = 301")).as("o de B segue pendente").isEqualTo("true");
		assertThat(doBanco("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 2 AND tipo = 'mensagens_por_hora' AND limiar = 100")).isEqualTo("1");
		assertThat(doBanco("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 1")).isEqualTo("0");
		// a janela móvel abre (a mais antiga sai dela): o lembrete de B dispara na volta seguinte
		avancar(3600 - 1200 + 60);
		ForaDoContexto.executar(lembretes::verificarUmaVez);
		assertThat(textosEnviados()).anyMatch(texto -> texto.startsWith("⏰ Lembrete: lembrete de B"));
		assertThat(doBanco("SELECT (disparado_em IS NOT NULL)::text FROM lembrete WHERE id = 301")).isEqualTo("true");
	}

	@Test
	void caf3_23_no_pessoal_o_custo_do_mes_estourado_so_registra_e_o_turno_responde() {
		PostgresDeTeste.comoDono("UPDATE limite_do_cliente SET custo_ia_mes_usd = 1");
		long c = autorizada(CLIENTE);
		inserirUso(c, CLIENTE, 5.0, agoraMais(-3600));
		postar(msg(CLIENTE).texto("oi"));
		esperarCerebro(1);
		assertThat(cerebro.chamadas()).as("o turno rodou mesmo estourado").hasSize(1);
		assertThat(jdbc.sql("SELECT count(*) FROM aviso_de_limite WHERE tipo = 'custo_ia_mes' AND limiar = 100").query(Long.class).single()).isEqualTo(1L);
	}

	@Test
	void caf3_22_sem_limite_nenhum_aviso_e_gravado() {
		long c = autorizada(CLIENTE);
		inserirUso(c, CLIENTE, 5000.0, agoraMais(-3600));
		postar(msg(CLIENTE).texto("oi"));
		esperarCerebro(1);
		assertThat(jdbc.sql("SELECT count(*) FROM aviso_de_limite").query(Long.class).single()).isZero();
	}
}
