package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * CA08.26 (D11) com os ganchos PADRÃO (sem os doubles de teste): mensagem autorizada de texto comum para AGENTE ou SERVICO não
 * envia nada e grava só o DEBUG; o Transcritor padrão é indisponível e cai no "Não consegui entender o áudio" com o ERROR de
 * roteamento.py:506. Este contexto NÃO importa o BaseDoTratador.
 */
@Timeout(90)
class GanchosPadraoTest extends BaseComEvolution {

	private boolean sohDebug() {
		return log.linhas().stream().noneMatch(l -> l.startsWith("ERROR ") || l.startsWith("WARNING "));
	}

	@Test
	void ca08_26_texto_comum_para_agente_nao_envia_nada_e_grava_so_o_debug() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE, "MSG-PADRAO").texto("oi"));
		esperarAte(() -> log.linhas().stream().anyMatch(l -> l.startsWith("DEBUG ") && (l.contains(CLIENTE) || l.contains("MSG-PADRAO"))), 10);
		aquietar();
		assertThat(envios()).isEmpty();
		assertThat(sohDebug()).as(log.tudo()).isTrue();
	}

	@Test
	void ca08_26_texto_comum_para_servico_nao_envia_nada_e_grava_so_o_debug() {
		long s = semearServico(1);
		conversa(idPrincipal, CLIENTE, "individual", 1, "SERVICO", s, 0, null);
		postar(msg(CLIENTE, "MSG-SERV").texto("oi"));
		esperarAte(() -> log.linhas().stream().anyMatch(l -> l.startsWith("DEBUG ") && (l.contains(CLIENTE) || l.contains("MSG-SERV"))), 10);
		aquietar();
		assertThat(envios()).isEmpty();
		assertThat(sohDebug()).as(log.tudo()).isTrue();
	}

	@Test
	void ca08_26_comandos_funcionam_sem_o_cerebro_real() {
		long c = autorizada(CLIENTE);
		postar(msg(CLIENTE).texto("ANOTAR sem cérebro"));
		esperarEnvios(1);
		assertThat(envios().getFirst().text()).isEqualTo("Anotado como fato 1.");
		assertThat(fatos(c)).containsExactly("sem cérebro");
	}

	@Test
	void ca08_19_com_o_transcritor_padrao_indisponivel_a_resposta_e_nao_consegui_e_o_error_sai() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).audio(5));
		esperarEnvios(1);
		assertThat(envios().getFirst().text()).isEqualTo(AudioNoTratadorTest.NAO_ENTENDI);
		assertThat(log.tem("ERROR", "Falha ao baixar ou transcrever o áudio")).as(log.tudo()).isTrue();
		assertThat(evo.chamadas("midia")).hasSize(1);
	}

	@Test
	void ca08_26_imagem_com_o_cerebro_padrao_baixa_e_nao_envia_nada() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).imagem("olha", "image/png"));
		esperarAte(() -> evo.chamadas("midia").size() == 1, 10);
		aquietar();
		assertThat(envios()).isEmpty();
	}
}
