package br.com.confirmia.assistente.atendimento.painel;

import java.util.concurrent.Semaphore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.base.whatsapp.NumeroDoCanal;
import br.com.confirmia.assistente.conversas.ExibicaoDeMensagem;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import tools.jackson.databind.ObjectMapper;

/**
 * A imagem recebida (rotas.py:295-338): busca na Evolution na hora, pelo canal do número, e devolve os bytes. Nada é guardado
 * (banco, disco ou log). No máximo 3 downloads em curso por processo (spec 25, CA25.11). Toda consulta exige a mensagem da
 * conversa do caminho (garantia 3).
 */
@Component
@NoPerfilAtendimento
public class ImagemDaMensagem {

	private static final Logger log = LoggerFactory.getLogger(ImagemDaMensagem.class);
	static final int LIMITE_IMAGEM_BYTES = 5 * 1024 * 1024;
	private static final ObjectMapper JSON = new ObjectMapper();

	/** Downloads simultâneos de mídia na Evolution, por processo. */
	private final Semaphore downloads = new Semaphore(3, true);
	private final JdbcClient jdbc;
	private final RepositorioDeNumeros numeros;
	private final Canais canais;

	ImagemDaMensagem(JdbcClient jdbc, RepositorioDeNumeros numeros, Canais canais) {
		this.jdbc = jdbc;
		this.numeros = numeros;
		this.canais = canais;
	}

	/** {@code _tipo_da_imagem}: pelos bytes mágicos (jpeg, png, gif e webp), ou null. */
	public static String tipoDaImagem(byte[] dados) {
		if (dados.length >= 3 && (dados[0] & 0xff) == 0xff && (dados[1] & 0xff) == 0xd8 && (dados[2] & 0xff) == 0xff) {
			return "image/jpeg";
		}
		if (comecaCom(dados, new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'})) {
			return "image/png";
		}
		if (comecaCom(dados, "GIF87a".getBytes(java.nio.charset.StandardCharsets.US_ASCII))
				|| comecaCom(dados, "GIF89a".getBytes(java.nio.charset.StandardCharsets.US_ASCII))) {
			return "image/gif";
		}
		if (dados.length >= 12 && comecaCom(dados, "RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII))
				&& dados[8] == 'W' && dados[9] == 'E' && dados[10] == 'B' && dados[11] == 'P') {
			return "image/webp";
		}
		return null;
	}

	private static boolean comecaCom(byte[] dados, byte[] prefixo) {
		if (dados.length < prefixo.length) {
			return false;
		}
		for (int i = 0; i < prefixo.length; i++) {
			if (dados[i] != prefixo[i]) {
				return false;
			}
		}
		return true;
	}

	private record Linha(String papel, String conteudo, String waMsgId, String jid, long numeroId) {
	}

	public ResponseEntity<byte[]> imagem(long conversaId, long mensagemId) {
		Linha linha = jdbc.sql("SELECT m.papel, m.conteudo, m.wa_msg_id, c.jid, c.numero_id FROM mensagem m "
				+ "JOIN conversa c ON c.id = m.conversa_id JOIN atendimento_conversa a ON a.conversa_id = c.id "
				+ "WHERE m.id = ? AND m.conversa_id = ?").params(mensagemId, conversaId)
				.query((rs, i) -> new Linha(rs.getString("papel"), rs.getString("conteudo"), rs.getString("wa_msg_id"),
						rs.getString("jid"), rs.getLong("numero_id")))
				.optional().orElse(null);
		if (linha == null || linha.waMsgId() == null || linha.waMsgId().isEmpty()
				|| !"imagem".equals(ExibicaoDeMensagem.paraExibicao(linha.conteudo(), linha.papel(), false, false).tipo())) {
			throw new ErroHttp(404, "Imagem não encontrada");
		}
		Numero numero = numeros.achar(linha.numeroId()).orElse(null);
		if (numero == null) {
			throw new ErroHttp(404, "Imagem não encontrada");
		}
		var chave = JSON.createObjectNode();
		chave.put("id", linha.waMsgId());
		chave.put("remoteJid", linha.jid());
		chave.put("fromMe", !"user".equals(linha.papel()));
		byte[] dados;
		try {
			downloads.acquire();
			try {
				dados = canais.doNumero(new NumeroDoCanal(numero.id(), numero.instancia(), numero.telefone(), numero.botLid(),
						numero.ativo(), numero.status())).baixarMidia(chave);
			}
			finally {
				downloads.release();
			}
		}
		catch (Exception falha) {
			if (falha instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			log.warn("Imagem indisponível (instância {}, mensagem {}): {}", numero.instancia(), mensagemId,
					falha.getClass().getSimpleName());
			throw new ErroHttp(502, "imagem_indisponivel");
		}
		if (dados == null || dados.length == 0) {
			throw new ErroHttp(502, "imagem_indisponivel");
		}
		if (dados.length > LIMITE_IMAGEM_BYTES) {
			throw new ErroHttp(422, "imagem_grande_demais");
		}
		String tipo = tipoDaImagem(dados);
		if (tipo == null) {
			throw new ErroHttp(415, "formato_nao_suportado");
		}
		return ResponseEntity.ok().contentType(MediaType.parseMediaType(tipo)).header("Cache-Control", "no-store")
				.header("X-Content-Type-Options", "nosniff").header("Content-Disposition", "inline").body(dados);
	}
}
