package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * CAU5.4.2 (spec U5 lote 2): para fatos iguais, a função única e o envio real ({@code PreparacaoDoPedido}) concordam sobre "a IA
 * responde". Divergências conhecidas (documentadas na spec, D3): {@code conectando} sem QR pendente (a função diz desconectado; o
 * envio só para com status desconectado) e o modo sombra (o envio rascunha, a função diz "acompanhado, não responde").
 */
@Timeout(120)
class RespostaDaIaParidadeTest extends BaseDoAtendimento {

	private static final String SEMPRE = "{\"seg\":[[\"00:00\",\"23:59\"]],\"ter\":[[\"00:00\",\"23:59\"]],\"qua\":[[\"00:00\",\"23:59\"]],"
			+ "\"qui\":[[\"00:00\",\"23:59\"]],\"sex\":[[\"00:00\",\"23:59\"]],\"sab\":[[\"00:00\",\"23:59\"]],\"dom\":[[\"00:00\",\"23:59\"]]}";
	/** Nunca aberto no instante do teste (sexta 2026-10-16 às 09:00): só a segunda tem faixa. */
	private static final String SO_SEGUNDA = "{\"seg\":[[\"08:00\",\"09:00\"]]}";

	@Autowired
	PreparacaoDoPedido preparacao;
	@Autowired
	LeitorDaRespostaDaIa leitor;

	private boolean envioResponde(long conversaId) {
		return preparacao.preparar(conversaId) instanceof Preparado;
	}

	private boolean funcaoResponde(long numeroId) {
		return leitor.porNumero(true).stream().filter(n -> n.numeroId() == numeroId).findFirst().orElseThrow().resposta().responde();
	}

	@Test
	void cau5_4_2_fatos_iguais_a_funcao_e_o_envio_concordam() {
		relogio.definir(LocalDateTime.of(2026, 10, 16, 9, 0, 0));
		var divergencias = new ArrayList<String>();
		int casos = 0;
		for (String status : new String[]{"conectado", "desconectado"}) {
			for (int ativo : new int[]{1, 0}) {
				for (String modo : new String[]{"desligado", "ia_primeiro", "humano_primeiro", "so_fora_do_horario"}) {
					for (boolean servicos : new boolean[]{true, false}) {
						for (String horario : new String[]{SEMPRE, SO_SEGUNDA, "{}"}) {
							jdbc.sql("DELETE FROM mensagem").update();
							jdbc.sql("DELETE FROM atendimento_conversa").update();
							jdbc.sql("DELETE FROM conversa").update();
							jdbc.sql("UPDATE numero SET status = ?, ativo = ? WHERE id = ?").params(status, ativo, numA).update();
							config(numA, "modo", modo, "horario_json", horario, "fuso", "America/Sao_Paulo", "ia_base",
									servicos ? BASE_COM_SERVICOS : null);
							long conversa = semearConversa(numA, CLI, "Maria", "ia");
							semearMensagem(conversa, "user", "oi", "2026-10-16T08:59:00");
							boolean esperado = funcaoResponde(numA);
							boolean envio = envioResponde(conversa);
							casos++;
							if (esperado != envio) {
								divergencias
										.add(status + "/" + ativo + "/" + modo + "/" + servicos + "/" + horario + " função=" + esperado + " envio=" + envio);
							}
						}
					}
				}
			}
		}
		assertThat(casos).isEqualTo(96);
		assertThat(divergencias).as("a IA responde por uma regra só").isEmpty();
	}

	@Test
	void cau5_4_2_conectando_sem_qr_pendente_e_a_divergencia_documentada() {
		jdbc.sql("UPDATE numero SET status = 'conectando' WHERE id = ?").params(numA).update();
		config(numA, "modo", "ia_primeiro", "horario_json", SEMPRE, "ia_base", BASE_COM_SERVICOS);
		long conversa = semearConversa(numA, CLI, "Maria", "ia");
		semearMensagem(conversa, "user", "oi", "2026-10-16T08:59:00");
		// a função: sem sessão (sem pareamento) o número está desconectado
		assertThat(funcaoResponde(numA)).isFalse();
		// o envio, que a spec não muda, ainda tenta
		assertThat(envioResponde(conversa)).isTrue();
	}

	@Autowired
	br.com.confirmia.assistente.numeros.conexao.EstadoDasConexoes conexoes;

	private long conversaPronta(String modo) {
		relogio.definir(LocalDateTime.of(2026, 10, 16, 9, 0, 0));
		config(numA, "modo", modo, "horario_json", SEMPRE, "ia_base", BASE_COM_SERVICOS);
		long conversa = semearConversa(numA, CLI, "Maria", "ia");
		semearMensagem(conversa, "user", "oi", "2026-10-16T08:59:00");
		return conversa;
	}

	private String motivoDaFuncao() {
		return leitor.porNumero(true).stream().filter(n -> n.numeroId() == numA).findFirst().orElseThrow().resposta().motivo();
	}

	@Test
	void cau5_4_2_limite_por_hora_a_funcao_e_o_envio_concordam_que_nao_responde() {
		long conversa = conversaPronta("ia_primeiro");
		semearMensagem(conversa, "assistant", "resposta", "2026-10-16T08:30:00");
		semearMensagem(conversa, "user", "e entao?", "2026-10-16T08:59:30");
		config(numA, "max_respostas_hora", 1);
		assertThat(motivoDaFuncao()).isEqualTo("limite_hora");
		// o envio transfere para a equipe (Automatica), nada é pedido à IA
		assertThat(preparacao.preparar(conversa)).isInstanceOf(Automatica.class);
	}

	@Test
	void cau5_4_2_provedor_ausente_a_funcao_e_o_envio_concordam_que_nao_responde() {
		long conversa = conversaPronta("ia_primeiro");
		empresa.configurado = false;
		assertThat(motivoDaFuncao()).isEqualTo("sem_provedor");
		assertThat(preparacao.preparar(conversa)).isNull();
	}

	@Test
	void cau5_4_2_divergencia_papel_comandos_a_funcao_diz_comandos_e_o_envio_nao_olha_o_papel_do_modo_real() {
		long conversa = conversaPronta("ia_primeiro");
		config(numA, "papel", "comandos");
		assertThat(motivoDaFuncao()).isEqualTo("comandos");
		// o número de comandos não atende cliente pelo webhook; o envio, se chamado, só olha o modo (divergência fixada)
		assertThat(preparacao.preparar(conversa) instanceof Preparado).isTrue();
	}

	@Test
	void cau5_4_2_divergencia_sombra_a_funcao_diz_acompanhado_e_o_envio_rascunha() {
		long conversa = conversaPronta("sombra");
		assertThat(motivoDaFuncao()).isEqualTo("sombra");
		assertThat(preparacao.preparar(conversa) instanceof Preparado).isTrue();
	}

	@Test
	void cau5_4_2_divergencia_status_desconhecido_a_funcao_diz_desconectado_e_o_envio_ainda_tenta() {
		long conversa = conversaPronta("ia_primeiro");
		jdbc.sql("UPDATE numero SET status = 'desconhecido' WHERE id = ?").params(numA).update();
		assertThat(motivoDaFuncao()).isEqualTo("desconectado");
		assertThat(preparacao.preparar(conversa) instanceof Preparado).isTrue();
	}

	@Test
	void cau5_4_2_divergencia_conectando_com_pareamento_ativo_a_funcao_diz_desconectado_e_o_envio_ainda_tenta() {
		long conversa = conversaPronta("ia_primeiro");
		jdbc.sql("UPDATE numero SET status = 'conectando' WHERE id = ?").params(numA).update();
		conexoes.marcarPareamento(numA);
		try {
			assertThat(leitor.porNumero(true).stream().filter(n -> n.numeroId() == numA).findFirst().orElseThrow().conexao()).isEqualTo("conectando");
			assertThat(motivoDaFuncao()).as("o QR ainda não foi lido: não responde").isEqualTo("desconectado");
			assertThat(preparacao.preparar(conversa) instanceof Preparado).isTrue();
		}
		finally {
			conexoes.removerPareamento(numA);
		}
	}
}
