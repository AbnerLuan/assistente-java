package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.agentes.DisparoDeLembretes;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.RelogioDeTeste;

/**
 * CAF3.7 e CAF3.13 (spec F3, F3a, D2 e D3), os lembretes do PESSOAL com dois clientes: com um lembrete vencido em A (o da instalação) e outro em B,
 * uma volta do disparo (numa thread sem cliente, como o laço) envia os dois, cada um pelo número do seu cliente (pela Evolution falsa), e os dois ficam
 * marcados, cada um no seu cliente. Substitui o "B intacto" do CAF2.17. A falha forçada só em A não impede o B, o {@code ERROR} cita a tarefa e o id
 * de A, e A dispara na volta seguinte.
 */
@Timeout(120)
@ExtendWith(OutputCaptureExtension.class)
class TarefasDeLembretesEntreClientesTest extends BaseDoTratador {

	@Autowired
	private DisparoDeLembretes lembretes;
	@MockitoSpyBean
	private RelogioDeTeste relogioEspiao;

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
	void caf3_7_uma_volta_dos_lembretes_envia_os_dois_cada_um_pelo_numero_do_seu_cliente_e_os_marca() {
		long c = autorizada(CLIENTE);
		long l = semearLembrete(c, "lembrete de A", agoraMais(-60));
		ForaDoContexto.executar(lembretes::verificarUmaVez);
		assertThat(envios().stream().map(e -> e.instancia() + ":" + e.text()).toList())
				.containsExactlyInAnyOrder(principal() + ":⏰ Lembrete: lembrete de A", "cliente-b:⏰ Lembrete: lembrete de B");
		assertThat(deB("SELECT string_agg(id || ':' || tenant_id || ':' || (disparado_em IS NOT NULL), ',' ORDER BY id) FROM lembrete"))
				.isEqualTo(l + ":1:true,301:2:true");
		assertThat(deB("SELECT string_agg(DISTINCT tenant_id::text, ',') FROM mensagem_enviada")).as("a mensagem enviada de B no cliente de B")
				.isEqualTo("1,2");
	}

	@Test
	void caf3_13_a_falha_do_cliente_a_nos_lembretes_nao_impede_o_b_e_a_volta_seguinte_trata_a(CapturedOutput saida) {
		long c = autorizada(CLIENTE);
		long l = semearLembrete(c, "lembrete de A", agoraMais(-60));
		// O dublê do colaborador que lança no cliente A: o relógio, lido no começo da volta de cada cliente
		Mockito.doAnswer(chamada -> {
			if (ContextoDoCliente.atual().map(cliente -> cliente.valor() == 1).orElse(false)) {
				throw new IllegalStateException("falha forçada no cliente A");
			}
			return chamada.callRealMethod();
		}).when(relogioEspiao).instant();
		try {
			ForaDoContexto.executar(lembretes::verificarUmaVez);
		}
		finally {
			Mockito.reset(relogioEspiao);
		}
		assertThat(envios().stream().map(e -> e.text()).toList()).as("B tratado na mesma volta, A não").containsExactly("⏰ Lembrete: lembrete de B");
		assertThat(saida.getAll()).contains("Tarefa lembretes: falha no cliente 1").doesNotContain("falha forçada no cliente A");
		assertThat(jdbc.sql("SELECT disparado_em IS NOT NULL FROM lembrete WHERE id = ?").param(l).query(Boolean.class).single()).isFalse();
		ForaDoContexto.executar(lembretes::verificarUmaVez);
		assertThat(textosEnviados()).as("sem a falha, A é tratado na volta seguinte").contains("⏰ Lembrete: lembrete de A");
	}
}
