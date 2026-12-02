package br.com.confirmia.assistente.agenda.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.ConfiguracaoDaAgenda;
import br.com.confirmia.assistente.agenda.ErrosDeValidacao;
import br.com.confirmia.assistente.atendimento.agenda.BaseDaConfirmacao;

/**
 * A4 (quarta volta da AG5), no serviço: com a janela de envio configurada em 09:00 a 20:00, a agenda gravada com o aviso das 08:30 (o padrão da V48) não recebe 422 ao salvar outro campo; só
 * a hora do aviso mudada é conferida contra a janela configurada.
 */
@TestPropertySource(properties = "assistente.agenda.envios.janela-inicio=09:00")
class JanelaConfiguradaNoServicoTest extends BaseDaConfirmacao {

	@Autowired
	ConfiguracaoDaAgenda configuracao;

	private Agenda gravada() {
		return consultasDaAgenda.agenda();
	}

	@Test
	void salvar_outro_campo_com_a_hora_antiga_fora_da_janela_nao_da_422() {
		semearAg("UPDATE agenda SET aviso_sem_confirmacao_hora = '08:30' WHERE id = 1");
		var atual = gravada();
		assertThat(atual.avisoSemConfirmacaoHora()).isEqualTo("08:30");
		var salva = configuracao.salvarAgenda(new Agenda(atual.id(), atual.nome(), atual.fuso(), atual.expedienteJson(), atual.ativa(), atual.modoIa(),
				atual.antecedenciaMin(), atual.horizonteDias(), atual.passoMin(), 2, atual.maxFuturosPorContato(), atual.iaAlteraAteHoras(),
				atual.distribuicao(),
				atual.sugerirAposFaltas(), atual.pendenteValidadeMin(), atual.confirmacaoAtiva(), atual.confirmacaoHora(), atual.lembreteMinAntes(),
				atual.listaDeEspera(), atual.textoConfirmacao(), atual.textoLembrete(), atual.avisoSemConfirmacaoHora()));
		assertThat(salva.ofertas()).isEqualTo(2);
		assertThat(salva.avisoSemConfirmacaoHora()).isEqualTo("08:30");
	}

	@Test
	void mudar_a_hora_do_aviso_para_fora_da_janela_configurada_da_422_e_para_dentro_vale() {
		var atual = gravada();
		assertThatThrownBy(() -> configuracao.salvarAgenda(atual.comAvisoSemConfirmacaoHora("08:45"))).isInstanceOfSatisfying(ErrosDeValidacao.class,
				e -> assertThat(e.campos()).containsOnlyKeys("aviso_sem_confirmacao_hora"));
		assertThat(configuracao.salvarAgenda(atual.comAvisoSemConfirmacaoHora("09:15")).avisoSemConfirmacaoHora()).isEqualTo("09:15");
	}
}
