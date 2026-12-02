package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;

/**
 * CAG6.8 (DG6.6 e DG6.7): a entrada vence em {@code valido_ate}, termina quando a conversa marca o serviço por outro caminho e nunca há uma segunda entrada ativa da mesma conversa e serviço
 * (pelo domínio e pela ferramenta da IA); a ferramenta só aparece com a lista de espera ligada na agenda.
 */
class FimDaEntradaTest extends BaseDaEspera {

	@Test
	void cag6_8_a_entrada_vence_em_valido_ate() {
		long ana = conversaDe(CLI, "Ana");
		var a = entrar(ana, dias(), periodos());
		assertThat(a.validoAte()).isEqualTo(LocalDate.of(2026, 11, 14));

		assertThat(espera.vencerEntradas(LocalDate.of(2026, 11, 14))).as("no último dia ainda vale").isZero();
		assertThat(espera.vencerEntradas(LocalDate.of(2026, 11, 15))).isEqualTo(1);
		assertThat(situacaoDaEntrada(a.id())).isEqualTo("expirada");
	}

	@Test
	void cag6_8_a_conversa_que_marca_o_servico_por_outro_caminho_atende_a_entrada() {
		long ana = conversaDe(CLI, "Ana");
		var a = entrar(ana, dias(), periodos());

		operacoesDaAgenda.marcar(new PedidoDeMarcacao(1, 1L, null, quintaProxima(10, 0), null, null, new PedidoDeMarcacao.Contato(ana, "Ana", null),
				Origem.PAINEL, false, false, "", null, Autor.painel(7)));
		lacoDaEspera.voltarEmCadaCliente();

		assertThat(situacaoDaEntrada(a.id())).isEqualTo("atendida");
	}

	@Test
	void cag6_8_segunda_entrada_da_mesma_conversa_e_servico_e_recusada_e_a_que_saiu_pode_voltar() {
		long ana = conversaDe(CLI, "Ana");
		var a = entrar(ana, dias(), periodos());
		assertThatThrownBy(() -> entrar(ana, dias(), periodos())).isInstanceOfSatisfying(ErroDaAgenda.class,
				e -> assertThat(e.codigo()).isEqualTo("ja_na_lista"));
		assertThat(contarDaAgenda("agenda_espera")).isEqualTo(1);

		espera.sair(a.id(), Autor.painel(7));
		assertThat(situacaoDaEntrada(a.id())).isEqualTo("saiu");
		entrar(ana, dias(), periodos());
		assertThat(contarDaAgenda("agenda_espera")).as("a que saiu fica no histórico e a nova entra").isEqualTo(2);
	}

	@Test
	void cag6_8_a_ferramenta_entra_na_lista_e_recusa_a_segunda_entrada() {
		ligar("ia_primeiro");
		conversaDe(CLI, "Ana");
		roteiro(ferramenta("agenda_lista_de_espera", Map.of("servico_id", 1, "dias", java.util.List.of("qui"), "periodos", java.util.List.of("tarde"))),
				responder("Coloquei você na lista."));
		cicloCom("não tem horário? me coloca na lista de espera, quintas à tarde");

		var corpo = chamadas().getFirst().json();
		assertThat(corpo.path("tools")).as("decidir, as cinco da agenda e a da lista de espera").hasSize(7);
		assertThat(corpo.path("tools").get(6).path("name").asString()).isEqualTo("agenda_lista_de_espera");
		var linha = jdbc.sql("SELECT situacao, origem FROM agenda_espera").query().singleRow();
		assertThat(linha.get("situacao")).isEqualTo("ativa");
		assertThat(linha.get("origem")).isEqualTo("ia");
		assertThat(chamadas().getLast().json().path("messages").get(2).path("content").get(0).path("content").asString())
				.contains("Coloquei você na lista de espera de Corte; se abrir um horário às quintas, à tarde, te aviso aqui.");

		roteiro(ferramenta("agenda_lista_de_espera", Map.of("servico_id", 1)), responder("Você já está na lista."));
		cicloCom("me coloca na lista de novo");
		assertThat(chamadas().getLast().json().path("messages").get(2).path("content").get(0).path("content").asString()).contains("\"erro\":\"ja_na_lista\"");
		assertThat(contarDaAgenda("agenda_espera")).isEqualTo(1);
	}

	@Test
	void cag6_8_sem_a_lista_ligada_a_ferramenta_nao_vai_ao_modelo_e_nao_executa() {
		semearAg("UPDATE agenda SET lista_de_espera = false WHERE id = 1");
		ligar("ia_primeiro");
		conversaDe(CLI, "Ana");
		roteiro(ferramenta("agenda_lista_de_espera", Map.of("servico_id", 1)), responder("Não consigo."));
		cicloCom("me coloca na lista de espera");

		assertThat(chamadas().getFirst().json().path("tools")).hasSize(6);
		assertThat(contarDaAgenda("agenda_espera")).isZero();
		// e a lista desligada não grava vaga quando um horário abre
		liberar(ocupar(quintaProxima(15, 0)));
		assertThat(contarDaAgenda("agenda_vaga")).isZero();
	}
}
