package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.atendimento.indicadores.SemRespostaAgora;

/**
 * CAG3.1, CAG3.2 e CAG3.6 (spec G, G3), no atendimento de ponta a ponta (webhook simulado, agendador, Evolution e empresa falsas): o contato da lista "a IA não responde" tem a mensagem gravada na
 * conversa, mas a IA não é chamada, nada é enviado, ninguém é avisado de "cliente esperando", e o evento fica na conversa; o contato de fora da lista é respondido (o controle de cada caso). O caso de
 * quebra é a lista mudar com o pedido já agendado ou já em preparo: nem assim a IA responde.
 */
@Timeout(300)
class ContatosIgnoradosNoAtendimentoTest extends BaseDosPortesFinais {

	@Autowired
	private ContatosIgnorados ignorados;
	@Autowired
	private ConferenciaDoEnvio conferencia;
	@Autowired
	private SemRespostaAgora semResposta;

	@BeforeEach
	void ligarAIa() {
		responderCom("A IA respondeu.");
		ligar("ia_primeiro");
	}

	private boolean ignoraEvento(long conversaId) {
		return eventos(conversaId).stream().anyMatch(e -> ContatosIgnorados.TIPO_DO_EVENTO.equals(e.get("tipo")));
	}

	@SuppressWarnings("unchecked")
	private List<Long> esperandoResposta() {
		return ((List<Map<String, Object>>) semResposta.listar(null, 50).get("conversas")).stream().map(c -> ((Number) c.get("conversa_id")).longValue())
				.toList();
	}

	// CAG3.1
	@Test
	void cag3_1_contato_na_lista_tem_a_mensagem_gravada_mas_a_ia_nao_responde_nem_alerta() {
		ignorados.incluir(numA, CLI_TEL, "Mãe", "teste");
		cliente("oi, tudo bem?");
		vencer();
		rodarAgendador();
		vencer(3600);
		rodarAgendador();

		long conversa = convA();
		assertThat(mensagensDe(numA, CLI)).as("a mensagem chega e fica em Conversas").hasSize(1);
		assertThat(pedidos()).as("nenhum pedido de IA").isEmpty();
		assertThat(empresa.quantos()).as("a empresa nunca é chamada").isZero();
		assertThat(enviadasAo(CLI)).as("nada é enviado ao contato").isEmpty();
		assertThat(linhaDe(conversa).get("responder_em")).as("nada agendado").isNull();
		assertThat(linhaDe(conversa).get("aguardando_humano_desde")).isNull();
		assertThat(ignoraEvento(conversa)).as("o evento fica na conversa").isTrue();
		assertThat(esperandoResposta()).as("não é cliente esperando (1 h depois)").doesNotContain(conversa);
		assertThat(estadoDaConversa()).as("o estado da conversa não muda").isEqualTo("ia");

		// o controle: outro contato do mesmo número, fora da lista, é respondido
		clienteEm("atend-a", numA, CLI2, "oi, tudo bem?");
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI2)).containsExactly("A IA respondeu.");
		assertThat(pedidos()).hasSize(1);
		assertThat(ignoraEvento(conversaId(numA, CLI2))).isFalse();
	}

	@Test
	void cag3_1_o_evento_so_se_repete_depois_de_outro_evento_da_conversa() {
		ignorados.incluir(numA, CLI_TEL, "", "teste");
		cliente("primeira");
		cliente("segunda");
		cliente("terceira");
		assertThat(eventos(convA()).stream().filter(e -> ContatosIgnorados.TIPO_DO_EVENTO.equals(e.get("tipo"))).count())
				.as("uma linha por sequência, não uma por mensagem").isEqualTo(1);
	}

	@Test
	void cag3_1_a_lista_e_por_numero_o_mesmo_contato_em_outro_numero_e_respondido() {
		ignorados.incluir(numA, CLI_TEL, "", "teste");
		ligar(numB, "ia_primeiro");
		clienteEm("atend-b", numB, CLI, "oi");
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).as("no número B ele não está na lista").containsExactly("A IA respondeu.");
		assertThat(ignorados.ignorado(numB, CLI)).isFalse();
		assertThat(ignorados.ignorado(numA, CLI)).isTrue();
	}

	// CAG3.2
	@Test
	void cag3_2_tirar_da_lista_volta_a_responder_as_mensagens_seguintes_e_nao_as_antigas() {
		ignorados.incluir(numA, CLI_TEL, "", "teste");
		cliente("primeira, enquanto ignorado");
		vencer();
		rodarAgendador();
		assertThat(pedidos()).isEmpty();

		assertThat(ignorados.remover(numA, CLI_TEL)).isTrue();
		vencer(3600);
		rodarAgendador();
		assertThat(pedidos()).as("a mensagem antiga não é respondida").isEmpty();
		assertThat(enviadasAo(CLI)).isEmpty();

		cliente("segunda, já fora da lista");
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).as("a seguinte é respondida").containsExactly("A IA respondeu.");
		assertThat(pedidos()).hasSize(1);
	}

	// CAG3.6
	@Test
	void cag3_6_contato_que_chega_por_lid_e_reconhecido_quando_adicionado_pelo_atalho_da_conversa() {
		// a primeira chega pelo identificador LID (o telefone vem em remoteJidAlt); nada na lista ainda: a IA responde
		postar("atend-a", msg("99887766554433@lid", "WA-LID-1").remoteJidAlt(CLI).texto("oi, sou novo"));
		esperarMensagens(numA, CLI, 1);
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).containsExactly("A IA respondeu.");

		// o atalho da conversa aberta: "IA responde: Não"
		ignorados.configurarConversa(convA(), numA, CLI, false, "", false, "teste");
		assertThat(ignorados.listar(numA)).extracting(ContatosIgnorados.Ignorado::contato).containsExactly(CLI_TEL);

		postar("atend-a", msg("99887766554433@lid", "WA-LID-2").remoteJidAlt(CLI).texto("e agora?"));
		esperarMensagens(numA, CLI, 3);
		vencer(3600);
		rodarAgendador();
		assertThat(enviadasAo(CLI)).as("a segunda, pelo mesmo LID, não é respondida").hasSize(1);
		assertThat(pedidos()).hasSize(1);
		assertThat(ignoraEvento(convA())).isTrue();
	}

	@Test
	void cag3_6_o_celular_com_e_sem_o_nono_digito_e_o_mesmo_contato() {
		// o jid do webhook (13 dígitos, com o 9) e a lista (12 dígitos, sem o 9)
		ignorados.incluir(numA, "554299990001", "", "teste");
		assertThat(ignorados.ignorado(numA, CLI)).isTrue();
		cliente("oi");
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(pedidos()).isEmpty();
		// e o inverso: na lista com o 9, o jid sem o 9
		assertThat(ignorados.remover(numA, CLI_TEL)).as("remove pela forma com 9").isTrue();
		ignorados.incluir(numA, CLI_TEL, "", "teste");
		assertThat(ignorados.ignorado(numA, "554299990001@s.whatsapp.net")).isTrue();
		assertThatDuplicado();
	}

	private void assertThatDuplicado() {
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> ignorados.incluir(numA, "554299990001", "", "teste"))
				.isInstanceOf(ContatosIgnorados.Repetido.class);
	}

	// caso de quebra: a lista muda com a resposta já agendada
	@Test
	void quebra_marcado_depois_de_agendada_a_resposta_nao_sai() {
		cliente("oi");
		assertThat(linhaDe(convA()).get("responder_em")).as("a resposta estava agendada").isNotNull();
		ignorados.incluir(numA, CLI_TEL, "", "teste");
		assertThat(linhaDe(convA()).get("responder_em")).as("a marca cancela o agendamento").isNull();
		vencer();
		rodarAgendador();
		vencer(3600);
		rodarAgendador();
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(empresa.quantos()).isZero();
	}

	// caso de quebra: a lista muda no meio do preparo, depois de o agendador pegar a conversa
	@Test
	void quebra_o_agendador_confere_a_lista_sob_o_lock_antes_de_abrir_o_pedido() {
		cliente("oi");
		vencer();
		// o agendador já vê a conversa vencida; a marca entra sem limpar o agendamento (a escrita direta imita a corrida)
		jdbc.sql("INSERT INTO contato_ignorado (numero_id, contato, criado_em, criado_por) VALUES (?, ?, now(), 'teste')").params(numA, CLI_TEL).update();
		rodarAgendador();
		assertThat(pedidos()).as("nenhum pedido aberto").isEmpty();
		assertThat(empresa.quantos()).isZero();
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(linhaDe(convA()).get("responder_em")).as("o agendamento acabou").isNull();
	}

	// caso de quebra: a lista muda enquanto a resposta já está pronta, antes do envio
	@Test
	void quebra_a_conferencia_de_antes_do_envio_barra_o_contato_marcado() {
		cliente("oi");
		long conversa = convA();
		assertThat(conferencia.motivoDoEstado(conversa, numA)).as("na lista não: pode enviar").isNull();
		ignorados.incluir(numA, CLI_TEL, "", "teste");
		assertThat(conferencia.motivoDoEstado(conversa, numA)).isEqualTo("ia_desligada");
		ignorados.remover(numA, CLI_TEL);
		assertThat(conferencia.motivoDoEstado(conversa, numA)).isNull();
	}

	@Test
	void quebra_a_resposta_pedida_antes_da_marca_nao_e_enviada_depois_dela() {
		cliente("oi");
		vencer();
		// a empresa responde só depois de a marca entrar: o pedido já foi aberto, a resposta volta, e o envio é barrado pela conferência
		empresa.handler = pedido -> {
			ignorados.incluir(numA, CLI_TEL, "", "teste");
			return EmpresaDeTeste.resposta("responder", Map.of("mensagens", List.of("A IA respondeu."))).apply(pedido);
		};
		rodarAgendador();
		assertThat(empresa.quantos()).as("o pedido chegou a sair").isEqualTo(1);
		assertThat(enviadasAo(CLI)).as("mas a resposta não chega ao contato").isEmpty();
		assertThat(pedidos().getFirst().get("descartada_motivo")).isEqualTo("ia_desligada");
	}

	@Test
	void a_lista_tem_no_maximo_200_por_numero_e_o_limite_e_de_cada_numero() {
		for (int i = 0; i < ContatosIgnorados.LIMITE_POR_NUMERO; i++) {
			ignorados.incluir(numA, "55429999" + String.format("%05d", i), "", "teste");
		}
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> ignorados.incluir(numA, "5511988887777", "", "teste"))
				.isInstanceOf(ContatosIgnorados.ListaCheia.class);
		ignorados.incluir(numB, "5511988887777", "", "teste");
		assertThat(ignorados.listar(numA)).hasSize(200);
		assertThat(ignorados.listar(numB)).hasSize(1);
	}
}
