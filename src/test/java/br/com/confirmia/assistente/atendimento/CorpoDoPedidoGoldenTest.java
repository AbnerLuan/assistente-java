package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.json.JsonDoPythonLido;

/**
 * CA28.4: o corpo do pedido ao endpoint da empresa (v1) e o envelope do gateway (v2, em claro), montados a partir do banco, ficam
 * byte a byte iguais ao gravado em {@code atendimento/pedido-golden/} (gerado com o código da spec 27, antes do pedido tipado).
 * Para regravar (só com o código de referência): {@code -Dgolden.gravar=true}.
 */
class CorpoDoPedidoGoldenTest extends BaseDoAgendador {

	private static final Path PASTA = Path.of("src/test/resources/atendimento/pedido-golden");

	private void msg(long c, String papel, String conteudo, String autor, String em) {
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, autor_nome, criado_em) VALUES (?, (SELECT jid FROM "
				+ "conversa WHERE id = ?), ?, ?, ?, ?)").params(c, c, papel, conteudo, autor, em).update();
	}

	private long ultima(long c) {
		return montagem.ultimaDoCliente(c);
	}

	/** v1 numa linha e v2 na seguinte, como os clientes serializam. */
	private String corpos(long c) {
		var pedido = montagem.montar(c, configs.config(numA), "id-golden", "real", ultima(c)).pedido();
		String v1 = ClienteDoEndpoint.corpoJson(pedido);
		String v2 = JsonDoPythonLido.dumps(EnvelopeDoGateway.montar(pedido), false);
		return v1 + "\n" + v2 + "\n";
	}

	private void conferir(String caso, String corpos) throws IOException {
		Path arquivo = PASTA.resolve(caso + ".txt");
		if (Boolean.getBoolean("golden.gravar")) {
			Files.writeString(arquivo, corpos, StandardCharsets.UTF_8);
		}
		assertThat(Files.readAllBytes(arquivo)).as(caso).isEqualTo(corpos.getBytes(StandardCharsets.UTF_8));
	}

	@Test
	void ca28_4_completo_com_apelido_nome_telefone_do_numero_nono_digito_e_tipos_de_mensagem() throws IOException {
		jdbc.sql("UPDATE numero SET telefone = '554299990021' WHERE id = ?").param(numA).update();
		ligar("ia_primeiro");
		long c = semearConversa(numA, "554299540171@s.whatsapp.net", "Zé da Padaria 日本 😀", "ia");
		msg(c, "user", "Olá, bom dia", "Zé WhatsApp", "2026-10-16T14:00:00");
		msg(c, "assistant", "Bom dia! \"Como\" posso ajudar?\nLinha 2", null, "2026-10-16T14:01:00");
		msg(c, "atendente", "Aqui é o atendente: ção", "Atendente Zé", "2026-10-16T14:02:00");
		msg(c, "user", "[áudio] (não transcrito)", "Zé WhatsApp", "2026-10-16T14:10:00");
		msg(c, "user", "[áudio] quero um orçamento", "Zé WhatsApp", "2026-10-16T14:11:00");
		msg(c, "user", "[imagem] foto da peça", "Zé WhatsApp", "2026-10-16T14:12:00");
		msg(c, "user", "[mídia]", "Zé WhatsApp", "2026-10-16T14:13:00");
		msg(c, "user", "texto final", "Zé WhatsApp", "2026-10-16T14:14:00");
		conferir("completo", corpos(c));
	}

	@Test
	void ca28_4_sem_nome_sem_apelido_e_numero_sem_telefone_nem_apelido() throws IOException {
		jdbc.sql("UPDATE numero SET telefone = NULL, apelido = '' WHERE id = ?").param(numA).update();
		ligar("sombra");
		long c = semearConversa(numA, "5542999540171@s.whatsapp.net", null, "ia");
		msg(c, "user", "oi", null, "2026-10-16T14:20:00");
		conferir("sem-nomes", corpos(c));
	}

	@Test
	void ca28_4_apelido_da_conversa_vale_quando_a_mensagem_nao_traz_nome() throws IOException {
		ligar("humano_primeiro");
		long c = semearConversa(numA, "554232221111@s.whatsapp.net", "Maria Apelido", "ia");
		msg(c, "user", "pergunta", "", "2026-10-16T14:20:00");
		conferir("so-apelido", corpos(c));
	}

	@Test
	void ca28_4_janela_de_24h_descarta_as_antigas_antes_das_novas_e_nao_as_novas() throws IOException {
		ligar("ia_primeiro");
		long c = semearConversa(numA, "5542999540171@s.whatsapp.net", "Cli", "ia");
		msg(c, "user", "antiga demais", "Cli", "2026-10-14T10:00:00");
		msg(c, "assistant", "resposta antiga", null, "2026-10-14T10:01:00");
		msg(c, "user", "ontem dentro da janela", "Cli", "2026-10-15T15:00:00");
		msg(c, "assistant", "resposta de ontem", null, "2026-10-15T15:01:00");
		msg(c, "user", "nova 1 muito antiga mas nova", "Cli", "2026-10-10T09:00:00");
		msg(c, "user", "nova 2", "Cli", "2026-10-16T14:25:00");
		conferir("janela-24h", corpos(c));
	}

	@Test
	void ca28_4_mais_de_30_mensagens_so_as_ultimas_30() throws IOException {
		ligar("ia_primeiro");
		long c = semearConversa(numA, "5542999540171@s.whatsapp.net", "Cli", "ia");
		for (int i = 1; i <= 35; i++) {
			msg(c, i % 2 == 1 ? "user" : "assistant", "m" + i, i % 2 == 1 ? "Cli" : null, "2026-10-16T13:%02d:00".formatted(i));
		}
		msg(c, "user", "ultima", "Cli", "2026-10-16T14:00:00");
		conferir("limite-30", corpos(c));
	}

	@ParameterizedTest
	@ValueSource(strings = {"dentro", "fora"})
	void ca28_4_so_fora_do_horario_dentro_e_fora(String quando) throws IOException {
		String faixa = quando.equals("dentro") ? "[[\"08:00\",\"18:00\"]]" : "[[\"08:00\",\"12:00\"]]";
		ligar("so_fora_do_horario", "horario_json", "{\"sex\":" + faixa + "}", "fuso", "America/Sao_Paulo");
		long c = semearConversa(numA, "5542999540171@s.whatsapp.net", "Cli", "ia");
		msg(c, "user", "oi", "Cli", "2026-10-16T14:20:00");
		conferir("horario-" + quando, corpos(c));
	}
}
