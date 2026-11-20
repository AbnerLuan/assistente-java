package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA08.25 (D12): imagem no destino AGENTE. mimetype fora de jpeg/png/gif/webp recusa sem baixar; falha no download e imagem
 * acima de 5 MiB recusam; 5 MiB exatos seguem ao cérebro com os bytes; "image/png; codecs=x" vale image/png. Em grupo nenhuma
 * recusa grava mensagem. Fonte: agentes.py:1063-1080, test_webhook.py (imagem_*).
 */
@Timeout(90)
class ImagemNoAgenteTest extends BaseDoTratador {

	private static final int CINCO_MIB = 5 * 1024 * 1024;

	// port: test_imagem_formato_nao_suportado
	@ParameterizedTest
	@ValueSource(strings = { "image/bmp", "image/heic", "image/tiff", "application/pdf", "IMAGE/PNG" })
	void ca08_25_formato_fora_da_lista_recusa_sem_baixar(String mimetype) {
		autorizada(CLIENTE);
		assertThat(respostaA(msg(CLIENTE).imagem(null, mimetype))).isEqualTo("Esse formato de imagem eu não consigo ler.");
		assertThat(evo.chamadas("midia")).isEmpty();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "image/jpeg", "image/png", "image/gif", "image/webp" })
	void ca08_25_formatos_aceitos_seguem_ao_cerebro_com_os_bytes(String mimetype) {
		autorizada(CLIENTE);
		evo.midia("conteudo-da-imagem".getBytes());
		postar(msg(CLIENTE).imagem("olha isso", mimetype));
		esperarCerebro(1);
		var c = cerebro.chamadas().getFirst();
		assertThat(c.imagem()).isEqualTo("conteudo-da-imagem".getBytes());
		assertThat(c.entrada().tipo()).isEqualTo("imagem");
		assertThat(c.entrada().mimetype()).isEqualTo(mimetype);
		assertThat(c.entrada().texto()).isEqualTo("olha isso");
		assertThat(evo.chamadas("midia")).hasSize(1);
	}

	// port: test_imagem_sem_legenda_grava_so_marcador (até o gancho)
	@Test
	void ca08_25_mimetype_ausente_vale_jpeg_e_com_parametro_vale_o_tipo() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).imagem(null, null));
		postar(msg(CLIENTE).imagem(null, ""));
		postar(msg(CLIENTE).imagem(null, "image/png; codecs=x"));
		esperarCerebro(3);
		var tipos = cerebro.chamadas().stream().map(c -> c.entrada().mimetype()).sorted().toList();
		assertThat(tipos).containsExactly("image/jpeg", "image/jpeg", "image/png");
	}

	// port: test_imagem_falha_no_download
	@Test
	void ca08_25_download_com_500_responde_nao_consegui_baixar() {
		autorizada(CLIENTE);
		evo.falhar("midia", "500");
		assertThat(respostaA(msg(CLIENTE).imagem(null, "image/png"))).isEqualTo("Não consegui baixar a imagem. Tenta mandar de novo.");
		assertThat(log.tem("ERROR", "Falha ao baixar a imagem")).isTrue();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	// port: test_imagem_grande_demais
	@Test
	void ca08_25_cinco_mib_mais_um_byte_responde_grande_demais() {
		autorizada(CLIENTE);
		evo.midia(new byte[CINCO_MIB + 1]);
		assertThat(respostaA(msg(CLIENTE).imagem(null, "image/png"))).isEqualTo("Imagem grande demais: o máximo é 5 MB.");
		assertThat(cerebro.chamadas()).isEmpty();
	}

	@Test
	void ca08_25_exatamente_cinco_mib_segue_ao_cerebro_com_os_bytes() {
		autorizada(CLIENTE);
		evo.midia(new byte[CINCO_MIB]);
		postar(msg(CLIENTE).imagem(null, "image/png"));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().imagem()).hasSize(CINCO_MIB);
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca08_25_em_grupo_nenhuma_recusa_grava_mensagem() {
		long g = grupo(GRUPO, true);
		postar(msg(GRUPO).participant(MEMBRO).imagem(null, "image/bmp"));
		esperarEnvios(1);
		evo.falhar("midia", "500");
		postar(msg(GRUPO).participant(MEMBRO).imagem(null, "image/png"));
		esperarEnvios(2);
		evo.curar("midia");
		evo.midia(new byte[CINCO_MIB + 1]);
		postar(msg(GRUPO).participant(MEMBRO).imagem(null, "image/png"));
		esperarEnvios(3);
		assertThat(envios()).extracting(BaseDeEnvio.Enviado::number).containsOnly(GRUPO);
		assertThat(contar("mensagem", "conversa_id = ?", g)).isZero();
	}

	// port: test_imagem_com_legenda_comando_nao_executa
	@Test
	void ca08_25_imagem_com_legenda_comando_nao_executa_e_vai_ao_cerebro() {
		long c = autorizada(CLIENTE);
		semearFato(c, "meu fato");
		jdbc.sql("UPDATE conversa SET contexto_desde_id = 7 WHERE id = ?").param(c).update();
		postar(msg(CLIENTE).imagem("LIMPAR", "image/png"));
		esperarCerebro(1);
		assertThat(conversaDe(c).get("contexto_desde_id")).isEqualTo(7);
		assertThat(envios()).isEmpty();
		postar(msg(CLIENTE).imagem("ANOTAR isso nao", "image/png"));
		esperarCerebro(2);
		assertThat(fatos(c)).containsExactly("meu fato");
	}

	// port: test_imagem_com_limite_nao_baixa
	@Test
	void ca08_25_imagem_com_limite_estourado_nao_baixa() {
		long c = autorizada(CLIENTE);
		jdbc.sql("UPDATE conversa SET limite_diario_usd = 0 WHERE id = ?").param(c).update();
		assertThat(respostaA(msg(CLIENTE).imagem(null, "image/png"))).startsWith("Limite diário de uso atingido");
		assertThat(evo.chamadas("midia")).isEmpty();
		assertThat(cerebro.chamadas()).isEmpty();
	}
}
