package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CA14.8: {@code GET /conversas/{id}/mensagens/{mensagem_id}/imagem}. Portado de test_qa_spec25_envio.py (CA25.11) e
 * test_ca25_12_v2_*. Evolution so a falsa ({@code getBase64FromMediaMessage}); nada e gravado no banco.
 */
class ImagemDaMensagemTest extends BaseDoPainelDoAtendimento {

	long conv;
	long msg;

	@BeforeEach
	void preparar() {
		conv = conversaDoAtendimento(numA, CLI, "ia", "Ana");
		msg = mensagem(conv, "user", "[imagem] foto", "2026-10-12T09:00:00", "WA-IMG-1");
		evo.midia(JPEG);
	}

	private Resp imagem(long conversa, long mensagem) {
		return get("/conversas/" + conversa + "/mensagens/" + mensagem + "/imagem");
	}

	@Test
	void ca14_8_unitario_tipo_da_imagem_pelos_bytes_magicos_e_bordas_do_riff_webp() {
		assertThat(ImagemDaMensagem.tipoDaImagem(JPEG)).isEqualTo("image/jpeg");
		assertThat(ImagemDaMensagem.tipoDaImagem(PNG)).isEqualTo("image/png");
		assertThat(ImagemDaMensagem.tipoDaImagem("GIF87a".getBytes())).isEqualTo("image/gif");
		assertThat(ImagemDaMensagem.tipoDaImagem(GIF)).isEqualTo("image/gif");
		assertThat(ImagemDaMensagem.tipoDaImagem(WEBP)).isEqualTo("image/webp");
		assertThat(ImagemDaMensagem.tipoDaImagem("RIFF\0\0\0\0WAVE".getBytes())).isNull();
		assertThat(ImagemDaMensagem.tipoDaImagem("RIFF\0\0\0\0WEB".getBytes())).isNull();
		assertThat(ImagemDaMensagem.tipoDaImagem("\u00ff\u00d8".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1))).isNull();
		assertThat(ImagemDaMensagem.tipoDaImagem(new byte[0])).isNull();
		assertThat(ImagemDaMensagem.tipoDaImagem("GIF88a".getBytes())).isNull();
	}

	@ParameterizedTest
	@CsvSource({ "JPEG,image/jpeg", "PNG,image/png", "GIF,image/gif", "WEBP,image/webp" })
	void ca14_8_devolve_os_bytes_com_tipo_detectado_e_os_quatro_cabecalhos(String nome, String tipo) {
		byte[] bytes = switch (nome) {
			case "JPEG" -> JPEG;
			case "PNG" -> PNG;
			case "GIF" -> GIF;
			default -> WEBP;
		};
		evo.midia(bytes);
		var r = imagem(conv, msg);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.bytes()).isEqualTo(bytes);
		assertThat(r.cabecalho("Content-Type")).isEqualTo(tipo);
		assertThat(r.cabecalho("Cache-Control")).isEqualTo("no-store");
		assertThat(r.cabecalho("X-Content-Type-Options")).isEqualTo("nosniff");
		assertThat(r.cabecalho("Content-Disposition")).isEqualTo("inline");
	}

	@Test
	void ca14_8_key_com_id_jid_e_fromme_pelo_papel_e_pela_instancia_do_numero() {
		imagem(conv, msg);
		var p = evo.chamadas("midia").getFirst();
		assertThat(p.caminho()).endsWith("/atend-a");
		var key = p.json().path("message").path("key");
		assertThat(key.path("id").asString()).isEqualTo("WA-IMG-1");
		assertThat(key.path("remoteJid").asString()).isEqualTo(CLI);
		assertThat(key.path("fromMe").asBoolean()).isFalse();
		long doAtendente = mensagem(conv, "atendente", "[imagem] do celular", "2026-10-12T09:01:00", "WA-IMG-2");
		assertThat(imagem(conv, doAtendente).status()).as("imagem do atendente no celular tambem abre").isEqualTo(200);
		assertThat(evo.chamadas("midia").getLast().json().path("message").path("key").path("fromMe").asBoolean()).isTrue();
	}

	@Test
	void ca14_8_404_imagem_nao_encontrada_sem_pedido_a_evolution() {
		long outra = conversaDoAtendimento(numA, CLI2, "ia", "B");
		long audio = mensagem(conv, "user", "[áudio] oi", "2026-10-12T09:00:00", "WA-A");
		long midia = mensagem(conv, "user", "[mídia] doc", "2026-10-12T09:00:00", "WA-M");
		long digitado = mensagem(conv, "user", "\\[imagem] x", "2026-10-12T09:00:00", "WA-D");
		long semId = mensagem(conv, "user", "[imagem] sem id", "2026-10-12T09:00:00", null);
		for (long m : new long[] { audio, midia, digitado, semId }) {
			var r = imagem(conv, m);
			assertThat(r.status()).isEqualTo(404);
			assertThat(r.detail()).isEqualTo("Imagem não encontrada");
		}
		assertThat(imagem(outra, msg).status()).as("mensagem de outra conversa").isEqualTo(404);
		long outroNumero = conversaDoAtendimento(numB, CLI, "ia", "C");
		assertThat(imagem(outroNumero, msg).status()).as("mensagem de outro numero").isEqualTo(404);
		assertThat(imagem(conv, 99999).status()).isEqualTo(404);
		assertThat(evo.chamadas("midia")).isEmpty();
	}

	@Test
	void ca14_8_conversa_fora_do_modulo_404_sem_evolution() {
		// port: test_ca25_12_v2_imagem_de_conversa_que_nao_e_do_modulo_404_sem_evolution
		// a conversa de AGENTE nao tem linha em atendimento_conversa (o JOIN da rota); mudar so o destino_modulo nao a tira do modulo
		jdbc.sql("DELETE FROM atendimento_conversa WHERE conversa_id = ?").param(conv).update();
		assertThat(imagem(conv, msg).status()).isEqualTo(404);
		assertThat(evo.chamadas("midia")).isEmpty();
	}

	@Test
	void ca14_8_mensagem_apagada_pela_retencao_da_404() {
		jdbc.sql("DELETE FROM mensagem WHERE id = ?").param(msg).update();
		assertThat(imagem(conv, msg).status()).isEqualTo(404);
	}

	@ParameterizedTest
	@CsvSource({ "500", "nao_json", "404", "403", "recusada", "derrubar" })
	void ca14_8_evolution_fora_ou_com_resposta_invalida_502_imagem_indisponivel_sem_vazar(String modo) {
		evo.falhar("midia", modo.equals("recusada") ? "derrubar" : modo);
		var r = imagem(conv, msg);
		assertThat(r.status()).isEqualTo(502);
		assertThat(r.detail()).isEqualTo("imagem_indisponivel");
		assertThat(r.corpo()).doesNotContain(EvolutionFalsa.CHAVE);
		assertThat(log.tem("WARNING", "Imagem indisponível (instância atend-a, mensagem " + msg + "): ")).isTrue();
		assertThat(log.tudo()).doesNotContain(EvolutionFalsa.CHAVE);
	}

	@Test
	void ca14_8_corpo_de_base64_invalido_ou_sem_o_campo_502() {
		evo.corpoDaMidia("{\"base64\":\"@@@nao-e-base64@@@\"}");
		assertThat(imagem(conv, msg).status()).isEqualTo(502);
		evo.corpoDaMidia("{\"outro\":1}");
		assertThat(imagem(conv, msg).status()).isEqualTo(502);
		evo.corpoDaMidia("{\"base64\":123}");
		assertThat(imagem(conv, msg).status()).isEqualTo(502);
	}

	@Test
	void ca14_8_limite_de_5mib_exatos_passam_e_um_byte_a_mais_da_422_imagem_grande_demais() {
		byte[] exato = new byte[5 * 1024 * 1024];
		System.arraycopy(JPEG, 0, exato, 0, 4);
		evo.midia(exato);
		assertThat(imagem(conv, msg).status()).isEqualTo(200);
		byte[] grande = new byte[5 * 1024 * 1024 + 1];
		System.arraycopy(JPEG, 0, grande, 0, 4);
		evo.midia(grande);
		var r = imagem(conv, msg);
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).isEqualTo("imagem_grande_demais");
	}

	@Test
	void ca14_8_formato_desconhecido_415_e_vazio_502() {
		evo.midia("%PDF-1.4 nao e imagem".getBytes());
		var r = imagem(conv, msg);
		assertThat(r.status()).isEqualTo(415);
		assertThat(r.detail()).isEqualTo("formato_nao_suportado");
		evo.midia(new byte[0]);
		assertThat(imagem(conv, msg).status()).isEqualTo(502);
	}

	@Test
	void ca14_8_nada_e_gravado_no_banco() {
		var antes = new ArrayList<Object>();
		for (String t : new String[] { "mensagem", "conversa", "mensagem_enviada", "atendimento_evento", "painel_auditoria",
				"atendimento_envio_painel" }) {
			antes.add(tabela(t));
		}
		imagem(conv, msg);
		var depois = new ArrayList<Object>();
		for (String t : new String[] { "mensagem", "conversa", "mensagem_enviada", "atendimento_evento", "painel_auditoria",
				"atendimento_envio_painel" }) {
			depois.add(tabela(t));
		}
		assertThat(depois).isEqualTo(antes);
	}

	@Test
	void ca14_8_com_6_pedidos_simultaneos_no_maximo_3_downloads_em_curso() {
		// CA25.11 / port: test_ca25_11_no_maximo_3_downloads_simultaneos
		var agora = new AtomicInteger();
		var maximo = new AtomicInteger();
		evo.aoReceber("midia", p -> {
			int n = agora.incrementAndGet();
			maximo.accumulateAndGet(n, Math::max);
			try {
				Thread.sleep(400);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			agora.decrementAndGet();
		});
		var tarefas = new ArrayList<Callable<Resp>>();
		for (int i = 0; i < 6; i++) {
			tarefas.add(() -> imagem(conv, msg));
		}
		var rs = emParalelo(tarefas);
		assertThat(rs.stream().map(Resp::status)).containsOnly(200);
		assertThat(maximo.get()).isLessThanOrEqualTo(3).isGreaterThanOrEqualTo(2);
	}

	@Test
	void ca14_8_instancia_de_outro_perfil_da_502() {
		jdbc.sql("UPDATE numero SET instancia = 'principal-pessoal' WHERE id = ?").param(numA).update();
		var r = imagem(conv, msg);
		assertThat(r.status()).isEqualTo(502);
		assertThat(evo.chamadas("midia")).isEmpty();
	}
}
