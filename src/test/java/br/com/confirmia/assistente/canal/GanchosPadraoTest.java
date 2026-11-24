package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import br.com.confirmia.assistente.base.teste.ConfigDoResolvedor;
import br.com.confirmia.assistente.base.teste.ResolvedorPorTabela;

/**
 * CA08.26 (D11) com os ganchos PADRÃO (sem os doubles de teste). A spec 10 preencheu os ganchos: o padrão agora é o cérebro real
 * ({@code RespostaComLlm}), o encaminhamento real ({@code EncaminhamentoHttp}) e o {@code TranscritorHttp}, todos presos ao
 * loopback pelo profile de teste. Aqui não há Anthropic nem transcritor alcançáveis (porta fechada do loopback): o agente responde
 * o aviso de falha e grava o ERROR; o serviço (host que não resolve, pela tabela de DNS de teste, sem rede) só registra o
 * WARNING e nada é enviado; o áudio cai na resposta e no ERROR da spec 08. Este contexto NÃO importa o BaseDoTratador.
 */
@Import(ConfigDoResolvedor.class)
@Timeout(90)
class GanchosPadraoTest extends BaseComEvolution {

	private static final String PROBLEMA = "Deu problema para gerar a resposta. Tenta de novo daqui a pouco.";

	@Autowired
	private ResolvedorPorTabela dns;

	@Test
	void ca10_cerebro_real_sem_anthropic_alcancavel_responde_o_aviso_e_grava_o_error_sem_gravar_mensagem() {
		long c = autorizada(CLIENTE);
		postar(msg(CLIENTE, "MSG-PADRAO").texto("oi"));
		esperarEnvios(1);
		aquietar();
		assertThat(envios().stream().map(e -> e.text()).toList()).containsExactly(PROBLEMA);
		assertThat(log.tem("ERROR", "Falha ao chamar a API da Anthropic")).as(log.tudo()).isTrue();
		assertThat(contar("mensagem", "conversa_id = ?", c)).isZero();
	}

	@Test
	void ca10_servico_real_com_host_que_nao_resolve_so_registra_o_warning_e_nao_envia_nada() {
		dns.zerar();
		dns.naoResolve("servico.example.com");
		long s = semearServico(1);
		conversa(idPrincipal, CLIENTE, "individual", 1, "SERVICO", s, 0, null);
		postar(msg(CLIENTE, "MSG-SERV").texto("oi"));
		esperarAte(() -> log.linhas().stream().anyMatch(l -> l.startsWith("WARNING ") && l.contains("host_nao_resolve")), 10);
		aquietar();
		assertThat(envios()).isEmpty();
		assertThat(log.tudo()).doesNotContain("servico.example.com");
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
	void ca10_imagem_com_o_cerebro_real_baixa_uma_vez_e_responde_o_aviso_quando_a_anthropic_nao_responde() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).imagem("olha", "image/png"));
		esperarEnvios(1);
		aquietar();
		assertThat(evo.chamadas("midia")).hasSize(1);
		assertThat(envios().stream().map(e -> e.text()).toList()).containsExactly(PROBLEMA);
	}
}
