package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * CA12.10 (D5, spec 27 do Python): o número com papel 'comandos' nunca abre conversa. A mensagem a ele vai ao encaixe
 * {@code ComandoDoColaborador} (a 13b o implementa no {@code ComandosDoColaborador}; a 12a tinha só o padrão, que gravava o DEBUG). O chat com esse número,
 * visto de outro número do bot (telefone com ou sem o nono dígito, ou LID), é ignorado. Só leitura: ganchos
 * {@code numero_de_comandos} e {@code jid_e_do_numero_de_comandos}.
 */
@Timeout(180)
class NumeroDeComandosTest extends BaseDoAtendimento {

	@MockitoSpyBean
	private ComandoDoColaborador encaixe;
	@Autowired
	private ModuloAtendimento modulo;

	private int chamadasAoEncaixe() {
		return Mockito.mockingDetails(encaixe).getInvocations().size();
	}

	private void numeroAEDeComandos() {
		jdbc.sql("UPDATE numero SET telefone = '5542911110000', bot_lid = '100000000000021@lid' WHERE id = ?").param(numA).update();
		config(numA, "papel", "comandos");
	}

	private void nadaNoBanco() {
		assertThat(totalDeConversas()).isZero();
		assertThat(contar("atendimento_conversa", "")).isZero();
		assertThat(contar("mensagem", "")).isZero();
		assertThat(contar("atendimento_comando", "")).isZero();
		assertThat(contar("atendimento_evento", "")).isZero();
		assertThat(contar("atendimento_pedido", "")).isZero();
	}

	// port: test_spec27_comandos.py (o número de comandos não abre conversa)
	@Test
	void ca12_10_a_mensagem_ao_numero_de_comandos_vai_ao_encaixe_e_nao_abre_conversa() {
		numeroAEDeComandos();
		postar("atend-a", msg(CLI, "CMD-A1").texto("pedido de tarefa").push("Colaborador"));
		esperarAte(() -> chamadasAoEncaixe() >= 1, 15);
		aquietarAtendimento();
		assertThat(conversaId(numA, CLI)).isNull();
		nadaNoBanco();
		// 13b: a mensagem chega ao ComandosDoColaborador; o remetente (CLI) não é corporativo nem autorizado: só o INFO, sem texto nem nome
		assertThat(log.tem("INFO", "Comando ignorado na instância atend-a: remetente_desconhecido")).as(log.tudo()).isTrue();
		assertThat(envios()).isEmpty();
		assertThat(log.tudo()).doesNotContain("pedido de tarefa").doesNotContain("Colaborador");
	}

	// port: test_qa_spec27_ataques.py (imagem, áudio e mídia ao número de comandos não baixam nem gravam)
	@Test
	void ca12_10_imagem_audio_e_midia_ao_numero_de_comandos_nao_baixam_nem_gravam() {
		numeroAEDeComandos();
		postar("atend-a", msg(CLI).imagem("foto", "image/png"));
		postar("atend-a", msg(CLI).audio(10));
		postar("atend-a", msg(CLI).cru(Map.of("stickerMessage", Map.of()), "stickerMessage"));
		postar("atend-a", msg(CLI).deMim().texto("eco ou aparelho"));
		aquietarAtendimento();
		assertThat(evo.chamadas("midia")).isEmpty();
		nadaNoBanco();
		assertThat(conversaId(numA, CLI)).isNull();
	}

	@Test
	void ca12_10_tipo_fora_do_modulo_sai_antes_do_encaixe() {
		numeroAEDeComandos();
		postar("atend-a", msg(CLI).cru(Map.of("reactionMessage", Map.of()), "reactionMessage"));
		aquietarAtendimento();
		assertThat(chamadasAoEncaixe()).isZero();
	}

	@Test
	void ca12_10_grupo_ao_numero_de_comandos_sai_antes_de_tudo() {
		numeroAEDeComandos();
		postar("atend-a", msg(GRUPO_INTERNO).participant(CLI).texto("oi"));
		aquietarAtendimento();
		assertThat(chamadasAoEncaixe()).isZero();
		nadaNoBanco();
	}

	@Test
	void ca12_10_o_numero_que_nao_e_de_comandos_segue_o_fluxo_normal() {
		numeroAEDeComandos();
		postar("atend-b", msg(CLI).texto("oi no B"));
		esperarMensagens(numB, CLI, 1);
		assertThat(chamadasAoEncaixe()).as("o encaixe só vale para o número de comandos").isZero();
		assertThat(estadoDe(numB, CLI)).isEqualTo("ia");
	}

	// port: test_spec27_comandos.py (chat com o número de comandos visto de outro número do bot)
	@Test
	void ca12_10_chat_com_o_numero_de_comandos_visto_de_outro_numero_e_ignorado_por_telefone_sem_nono_e_lid() {
		numeroAEDeComandos();
		int n = 0;
		for (String jid : new String[] { "5542911110000" + SUFIXO, "554211110000" + SUFIXO }) {
			String id = "VISTO-" + n++;
			postar("atend-b", msg(jid, id).texto("oi corporativo"));
			postar("atend-b", msg(jid).deMim().texto("resposta do corporativo"));
		}
		// Python: resolver_jid (roteamento.py:264-271) descarta @lid sem remoteJidAlt antes do módulo, sem log; o LID do
		// número de comandos só é reconhecido pelo gancho (ca12_10_os_ganchos_de_leitura_do_modulo).
		postar("atend-b", msg("100000000000021@lid", "VISTO-2").texto("oi corporativo"));
		aquietarAtendimento();
		assertThat(contar("conversa", "numero_id = ?", numB)).isZero();
		assertThat(contar("mensagem", "jid <> ?", "5500000000098" + SUFIXO)).isZero();
		assertThat(log.tem("DEBUG", "Mensagem VISTO-0 no chat com o número de comandos (instância atend-b): ignorada")).as(log.tudo()).isTrue();
		assertThat(log.tem("DEBUG", "Mensagem VISTO-1 no chat com o número de comandos (instância atend-b): ignorada")).as(log.tudo()).isTrue();
		assertThat(log.tudo()).as("@lid sem remoteJidAlt sai antes do módulo, sem log").doesNotContain("VISTO-2");
		assertThat(chamadasAoEncaixe()).isZero();
	}

	@Test
	void ca12_10_sem_numero_de_comandos_o_chat_com_qualquer_telefone_segue_normal() {
		postar("atend-b", msg("5542911110000" + SUFIXO).texto("oi"));
		esperarMensagens(numB, "5542911110000" + SUFIXO, 1);
	}

	@Test
	void ca12_10_os_ganchos_de_leitura_do_modulo() {
		assertThat(modulo.numeroDeComandos(numA)).isFalse();
		numeroAEDeComandos();
		assertThat(modulo.numeroDeComandos(numA)).isTrue();
		assertThat(modulo.numeroDeComandos(numB)).isFalse();
		assertThat(modulo.jidEDoNumeroDeComandos("554211110000" + SUFIXO)).isTrue();
		assertThat(modulo.jidEDoNumeroDeComandos("5542911110000" + SUFIXO)).isTrue();
		assertThat(modulo.jidEDoNumeroDeComandos("100000000000021@lid")).isTrue();
		assertThat(modulo.jidEDoNumeroDeComandos(CLI)).isFalse();
		assertThat(modulo.jidEDoNumeroDeComandos("100000000000099@lid")).isFalse();
		assertThat(desembrulhar(configs.numeroDeComandosId())).isEqualTo(numA);
	}

	@Test
	void ca12_10_comandos_autorizados_le_so_a_lista_de_strings_e_nunca_o_json_cru() {
		config(numA, "comandos_autorizados_json", "[\"5542999990001\", 5, null, \"x\"]");
		assertThat(configs.comandosAutorizados(configs.config(numA))).containsExactly("5542999990001", "x");
		config(numA, "comandos_autorizados_json", "{nao e json");
		assertThat(configs.comandosAutorizados(configs.config(numA))).isEmpty();
		config(numA, "comandos_autorizados_json", "{\"a\": 1}");
		assertThat(configs.comandosAutorizados(configs.config(numA))).isEmpty();
	}

	@Test
	void ca12_10_o_encaixe_e_a_implementacao_da_13b() {
		assertThat(AopProxyHelper.alvo(encaixe)).isInstanceOf(ComandosDoColaborador.class);
	}

	/** O spy do Mockito é uma subclasse do bean real. */
	static final class AopProxyHelper {

		static Object alvo(Object spy) {
			return spy;
		}
	}
}
