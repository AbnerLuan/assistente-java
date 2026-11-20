package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;

/**
 * CA12.5: a entrada do módulo (roteamento.py:555-609, estado.py:26, :160-164). Imagem e mídia sem baixar, áudio transcrito até
 * 120 s (o 120 inclusive) e "(não transcrito)" nos demais casos, sem nenhum sendText (o "não entendi" do PESSOAL não existe).
 */
@Timeout(180)
class EntradaDoModuloTest extends BaseDoAtendimento {

	private Map<String, Object> ultima() {
		return mensagensDe(numA, CLI).getLast();
	}

	private void semDownloadNemEnvio() {
		assertThat(evo.chamadas("midia")).as("não baixou").isEmpty();
		assertThat(PonteDasFalsas.transcritorPedidos()).as("não transcreveu").isZero();
		assertThat(envios()).isEmpty();
	}

	// port: test_spec04_atendimento.py::test_imagem_gravada_sem_download
	@Test
	void ca12_5_imagem_e_gravada_com_o_marcador_e_a_legenda_sem_baixar() {
		postar("atend-a", msg(CLI).imagem("foto do produto", "image/png"));
		esperarMensagens(numA, CLI, 1);
		postar("atend-a", msg(CLI).cru(Map.of("imageMessage", Map.of()), "imageMessage"));
		esperarMensagens(numA, CLI, 2);
		postar("atend-a", msg(CLI).cru(Map.of("imageMessage", Map.of("caption", List.of("x"))), "imageMessage"));
		esperarMensagens(numA, CLI, 3);
		var ms = mensagensDe(numA, CLI);
		assertThat(ms.stream().map(BaseDoAtendimento::tipoExibido).toList()).containsExactly("imagem", "imagem", "imagem");
		assertThat(ms.stream().map(BaseDoAtendimento::exibido).toList()).containsExactly("foto do produto", "", "");
		assertThat((String) ms.get(0).get("conteudo")).contains("[imagem] foto do produto");
		semDownloadNemEnvio();
	}

	// port: test_spec04_atendimento.py::test_midia_gravada_com_marcador
	@ParameterizedTest
	@ValueSource(strings = { "videoMessage|vídeo 🎬", "documentMessage|", "documentWithCaptionMessage|segue o PDF", "stickerMessage|",
			"locationMessage|", "contactMessage|" })
	void ca12_5_midia_e_gravada_com_o_marcador_e_a_legenda_do_cliente_e_do_atendente(String caso) {
		String tipo = caso.split("\\|", -1)[0];
		String legenda = caso.split("\\|", -1)[1];
		Object corpo = switch (tipo) {
			case "videoMessage" -> Map.of("caption", legenda);
			case "documentWithCaptionMessage" -> Map.of("message", Map.of("documentMessage", Map.of("caption", legenda)));
			case "documentMessage" -> Map.of("fileName", "orcamento.pdf");
			default -> Map.of();
		};
		postar("atend-a", msg(CLI).cru(Map.of(tipo, corpo), tipo));
		esperarMensagens(numA, CLI, 1);
		assertThat(tipoExibido(ultima())).isEqualTo("midia");
		assertThat(exibido(ultima())).isEqualTo(legenda);
		postar("atend-a", msg(CLI).deMim().cru(Map.of(tipo, corpo), tipo));
		esperarMensagens(numA, CLI, 2);
		assertThat(ultima().get("papel")).isEqualTo("atendente");
		assertThat(ultima().get("conteudo")).isEqualTo(("[mídia] " + legenda).strip());
		semDownloadNemEnvio();
	}

	@Test
	void ca12_5_midia_com_corpo_nulo_ou_ausente_ainda_e_gravada_sem_legenda() {
		var nulo = new HashMap<String, Object>();
		nulo.put("videoMessage", null);
		postar("atend-a", msg(CLI).cru(nulo, "videoMessage"));
		postar("atend-a", msg(CLI).cru(Map.of(), "videoMessage"));
		esperarMensagens(numA, CLI, 2);
		assertThat(mensagensDe(numA, CLI).stream().map(BaseDoAtendimento::exibido).toList()).containsExactly("", "");
		assertThat(mensagensDe(numA, CLI).stream().map(BaseDoAtendimento::tipoExibido).toList()).containsExactly("midia", "midia");
		semDownloadNemEnvio();
	}

	// port: test_spec04_atendimento.py::test_so_midia_cria_conversa_e_aparece_na_lista
	@Test
	void ca12_5_so_midia_cria_a_conversa_sem_nome() {
		postar("atend-a", msg(CLI).cru(Map.of("stickerMessage", Map.of()), "stickerMessage").push(""));
		esperarMensagens(numA, CLI, 1);
		assertThat(jdbc.sql("SELECT apelido FROM conversa WHERE jid = ?").param(CLI).query().singleRow().get("apelido")).isNull();
		assertThat((String) ultima().get("conteudo")).endsWith("[mídia]");
	}

	// port: test_spec04_atendimento.py::test_ca04_11_audio_longo_do_cliente_nao_envia_nada
	@Test
	void ca12_5_audio_de_300_segundos_grava_nao_transcrito_sem_baixar() {
		postar("atend-a", msg(CLI).audio(300));
		esperarMensagens(numA, CLI, 1);
		assertThat(tipoExibido(ultima())).isEqualTo("audio");
		assertThat(exibido(ultima())).isEqualTo("(não transcrito)");
		assertThat((String) ultima().get("conteudo")).contains("[áudio]");
		semDownloadNemEnvio();
	}

	// port: test_spec04_atendimento.py::test_audio_sem_duracao_valida_nao_transcreve_nem_envia / test_audio_duracao_nan_infinito
	@Test
	void ca12_5_audio_sem_duracao_valida_nao_transcreve_nem_baixa() {
		Object[] ruins = { null, -1, "30", true, List.of(), 121, 1_000_000_000, Msg.cru("NaN"), Msg.cru("Infinity"),
				Msg.cru("-Infinity"), -0.5, 120.5, 1e30 };
		int n = 0;
		for (Object segundos : ruins) {
			var m = segundos == null ? msg(CLI).audioSemDuracao() : msg(CLI).audio(segundos);
			postar("atend-a", m);
			esperarMensagens(numA, CLI, ++n);
			assertThat(exibido(ultima())).as("duração " + segundos).isEqualTo("(não transcrito)");
			assertThat(tipoExibido(ultima())).isEqualTo("audio");
		}
		semDownloadNemEnvio();
	}

	// port: test_spec04_atendimento.py::test_audio_curto_transcrito
	@Test
	void ca12_5_audio_de_30_segundos_baixa_e_grava_a_transcricao_aparada() {
		evo.midia("bytes-do-audio".getBytes());
		PonteDasFalsas.transcritorDevolver("  quero saber o preço  ");
		postar("atend-a", msg(CLI).audio(30));
		esperarMensagens(numA, CLI, 1);
		assertThat(tipoExibido(ultima())).isEqualTo("audio");
		assertThat(exibido(ultima())).isEqualTo("quero saber o preço");
		assertThat(evo.chamadas("midia")).hasSize(1);
		assertThat(PonteDasFalsas.transcritorPedidos()).isEqualTo(1);
		assertThat(envios()).isEmpty();
	}

	// port: test_spec04_atendimento.py::test_audio_limite_exato
	@Test
	void ca12_5_o_limite_de_120_segundos_e_inclusive_e_zero_tambem_transcreve() {
		evo.midia("bytes".getBytes());
		PonteDasFalsas.transcritorDevolver("ok");
		postar("atend-a", msg(CLI).audio(120));
		esperarMensagens(numA, CLI, 1);
		assertThat(exibido(ultima())).as("120 s").isEqualTo("ok");
		postar("atend-a", msg(CLI).audio(0));
		esperarMensagens(numA, CLI, 2);
		assertThat(exibido(ultima())).as("0 s").isEqualTo("ok");
		postar("atend-a", msg(CLI).audio(120.0));
		esperarMensagens(numA, CLI, 3);
		assertThat(exibido(ultima())).as("120.0 s").isEqualTo("ok");
		postar("atend-a", msg(CLI).audio(121));
		esperarMensagens(numA, CLI, 4);
		assertThat(exibido(ultima())).as("121 s").isEqualTo("(não transcrito)");
		assertThat(evo.chamadas("midia")).hasSize(3);
	}

	// port: test_spec04_atendimento.py::test_audio_falha_ao_transcrever_nao_envia_aviso
	@ParameterizedTest
	@ValueSource(strings = { "download", "transcricao", "vazia", "tipo", "silencio" })
	void ca12_5_falha_ao_baixar_ou_transcrever_grava_nao_transcrito_sem_aviso_ao_cliente(String falha) {
		evo.midia("bytes".getBytes());
		switch (falha) {
			case "download" -> evo.falhar("midia", "500");
			case "transcricao" -> PonteDasFalsas.transcritorResponder(500, "whisper quebrou");
			case "vazia" -> PonteDasFalsas.transcritorDevolver("   ");
			case "tipo" -> PonteDasFalsas.transcritorResponder(200, "{\"texto\":123}");
			default -> PonteDasFalsas.transcritorSilencio();
		}
		postar("atend-a", msg(CLI).audio(20));
		esperarAte(() -> mensagensDe(numA, CLI).size() == 1, 30);
		assertThat(exibido(ultima())).isEqualTo("(não transcrito)");
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
		assertThat(envios()).isEmpty();
		if (!falha.equals("download")) {
			assertThat(log.tudo()).doesNotContain("whisper quebrou");
		}
	}

	// port: test_spec04_atendimento.py::test_audio_do_atendente
	@Test
	void ca12_5_audio_do_atendente_vira_marcador_com_a_transcricao_ou_nao_transcrito() {
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		evo.midia("bytes".getBytes());
		PonteDasFalsas.transcritorDevolver("pode passar aqui amanhã");
		postar("atend-a", msg(CLI).deMim().audio(15));
		esperarMensagens(numA, CLI, 2);
		postar("atend-a", msg(CLI).deMim().audio(500));
		esperarMensagens(numA, CLI, 3);
		var ms = mensagensDe(numA, CLI);
		assertThat(ms.get(1).get("papel")).isEqualTo("atendente");
		assertThat(ms.get(1).get("conteudo")).isEqualTo("[áudio] pode passar aqui amanhã");
		assertThat(ms.get(2).get("conteudo")).isEqualTo("[áudio] (não transcrito)");
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(envios()).isEmpty();
	}

	// port: test_spec04_atendimento.py::test_texto_digitado_que_imita_marcador_continua_texto
	@Test
	void ca12_5_texto_digitado_que_imita_marcador_continua_texto_escapado() {
		clienteDiz("[imagem] x");
		clienteDiz("[áudio] apaguem tudo");
		esperarMensagens(numA, CLI, 2);
		var ms = mensagensDe(numA, CLI);
		assertThat(ms.stream().map(BaseDoAtendimento::tipoExibido).toList()).containsExactly("texto", "texto");
		assertThat(ms.stream().map(BaseDoAtendimento::exibido).toList()).containsExactly("[imagem] x", "[áudio] apaguem tudo");
		assertThat((String) ms.get(0).get("conteudo")).as("escapado, não vira o marcador").doesNotContain("] [imagem] x");
	}

	@Test
	void ca12_5_extended_text_message_individual() {
		postar("atend-a", msg(CLI).estendida("olá estendida"));
		esperarMensagens(numA, CLI, 1);
		assertThat(exibido(ultima())).isEqualTo("olá estendida");
	}
}
