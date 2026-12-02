package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * CAG8.6 por um caminho real (o gravador de logs ligado, como em produção): a recuperação das confirmações na subida loga pela classe do laço da agenda; a linha sai com a origem
 * {@code agenda}, no cliente do contexto, e a ficha a lê pelo acesso da equipe, sem nome nem telefone do contato.
 */
@TestPropertySource(properties = "assistente.registro.gravar=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class LogsRealDaAgendaNaFichaTest extends BaseDaAgendaNoPainel {

	@Autowired
	LacoDaConfirmacao confirmacao;

	@Test
	void cag8_6_a_recuperacao_na_subida_loga_com_origem_agenda_no_cliente_e_sem_dado_de_contato() throws Exception {
		compromisso(330, "painel", conversa, "marcado", "2026-12-15T10:00", "2026-12-15T11:00", "criado|painel|2026-12-10T09:00");
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				"INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado) VALUES (" + NUMERO
						+ ", 330, 'confirmacao', "
						+ l("2026-12-15T10:00") + ", " + l("2026-12-14T17:00") + ", 'reservada')");

		int incertas = ForaDoContexto.chamar(confirmacao::recuperarNaSubida);
		assertThat(incertas).isEqualTo(1);

		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), CLIENTE, "ver", null));
		List<String> linhas = new ArrayList<>();
		for (int tentativa = 0; tentativa < 100 && linhas.isEmpty(); tentativa++) {
			var r = obterFora("/api/logs?origem=agenda&limite=500", acesso);
			assertThat(status(r)).as(texto(r)).isEqualTo(200);
			for (JsonNode item : corpo(r).get("itens")) {
				linhas.add(item.get("mensagem").asString());
			}
			if (linhas.isEmpty()) {
				Thread.sleep(100);
			}
		}

		assertThat(linhas).anyMatch(m -> m.startsWith("Agenda: 1 confirmação(ões) ou lembrete(s) interrompido(s)"));
		assertThat(String.join("|", linhas)).doesNotContain("Contato 330").doesNotContainPattern("[0-9]{10,}");
		assertThat(comoSuperusuario("SELECT cliente_id FROM log_servidor WHERE origem = 'agenda' AND mensagem LIKE 'Agenda: 1 confirma%' LIMIT 1"))
				.isEqualTo(String.valueOf(CLIENTE));
	}
}
