package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.base.equipe.suporte.AtendimentosDeSuporte;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * O texto do resumo do atendimento nunca sai em log (spec Suporte, S2, D7; CAS.10): com o gravador do {@code log_servidor} ligado, nem a saída do processo, nem o
 * {@code log_servidor}, nem a auditoria, nem qualquer tabela de cliente (public) tem o texto; e uma falha do banco, cuja mensagem de SQL traria a linha, também não o leva.
 */
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = "assistente.registro.gravar=true")
class AtendimentoDeSuporteSemLogTest extends BaseDoSuporte {

	private static final String SENTINELA = "SENTINELA-DO-RESUMO-DE-SUPORTE-0042";

	@MockitoSpyBean
	private AtendimentosDeSuporte atendimentos;

	private String corpo() {
		return JSON.writeValueAsString(Map.of("canal", "whatsapp", "minutos", 10, "resumo", SENTINELA));
	}

	/** Quantas linhas de cada tabela de public têm o texto (lido como superusuário, passa o RLS). */
	private static int linhasDePublicComOTexto() throws SQLException {
		int achadas = 0;
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement()) {
			var tabelas = new ArrayList<String>();
			try (var rs = s.executeQuery("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE'")) {
				while (rs.next()) {
					tabelas.add(rs.getString(1));
				}
			}
			for (String tabela : tabelas) {
				try (var rs = s.executeQuery("SELECT count(*) FROM public.\"" + tabela + "\" t WHERE t::text LIKE '%" + SENTINELA + "%'")) {
					rs.next();
					achadas += rs.getInt(1);
				}
			}
		}
		return achadas;
	}

	@Test
	void cas10_o_texto_nao_sai_na_saida_nem_no_log_do_servidor_nem_em_tabela_de_cliente(CapturedOutput saida) throws Exception {
		assertThat(status(pedirFora("POST", LISTA + "/" + A + "/atendimentos", tokenDoDonoDaEquipe(), corpo()))).isEqualTo(201);
		assertThat(corpo(obterFora(LISTA + "/" + A, tokenDoDonoDaEquipe())).toString()).as("a ficha da equipe mostra o texto").contains(SENTINELA);
		Thread.sleep(300); // o gravador de logs escreve em outra thread
		assertThat(saida.getAll()).doesNotContain(SENTINELA);
		assertThat(comoSuperusuario(
				"SELECT count(*) FROM log_servidor WHERE mensagem LIKE '%" + SENTINELA + "%' OR coalesce(traceback, '') LIKE '%" + SENTINELA + "%'"))
				.isEqualTo("0");
		assertThat(linhasDePublicComOTexto()).as("nenhuma tabela de cliente (nem a auditoria) tem o texto").isZero();
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.atendimento_de_suporte WHERE resumo = '" + SENTINELA + "'")).as("só a camada da equipe")
				.isEqualTo("1");
	}

	@Test
	void cas10_a_falha_do_banco_com_o_texto_na_mensagem_vira_500_sem_o_texto_no_log_nem_na_resposta(CapturedOutput saida) throws Exception {
		Mockito.doThrow(new DataIntegrityViolationException("ERROR: new row violates check constraint; Detail: Failing row contains (1, " + SENTINELA + ")"))
				.when(atendimentos).registrar(Mockito.anyLong(), Mockito.anyLong(), Mockito.any(), Mockito.anyString(), Mockito.anyInt(), Mockito.anyString());
		var resposta = pedirFora("POST", LISTA + "/" + A + "/atendimentos", tokenDoDonoDaEquipe(), corpo());
		assertThat(status(resposta)).isEqualTo(500);
		assertThat(texto(resposta)).doesNotContain(SENTINELA);
		// o gravador de logs escreve em outra thread: espera a linha desta falha chegar (prova de que o teste olha o log de verdade)
		for (int i = 0; i < 50
				&& "0".equals(comoSuperusuario("SELECT count(*) FROM log_servidor WHERE mensagem LIKE 'Falha ao registrar o atendimento de suporte%'")); i++) {
			Thread.sleep(100);
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM log_servidor WHERE mensagem LIKE 'Falha ao registrar o atendimento de suporte do cliente 1%'"))
				.isEqualTo("1");
		assertThat(saida.getAll()).contains("Falha ao registrar o atendimento de suporte do cliente 1").doesNotContain(SENTINELA);
		assertThat(comoSuperusuario(
				"SELECT count(*) FROM log_servidor WHERE mensagem LIKE '%" + SENTINELA + "%' OR coalesce(traceback, '') LIKE '%" + SENTINELA + "%'"))
				.isEqualTo("0");
	}
}
