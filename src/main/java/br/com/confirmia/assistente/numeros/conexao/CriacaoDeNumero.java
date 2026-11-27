package br.com.confirmia.assistente.numeros.conexao;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.limites.PortaoDoNumeroNovo;
import br.com.confirmia.assistente.numeros.QrCodigo;
import br.com.confirmia.assistente.numeros.banco.Destino;
import br.com.confirmia.assistente.numeros.banco.InstanciaDuplicada;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;
import br.com.confirmia.assistente.numeros.evolution.ErroEvolution;
import br.com.confirmia.assistente.numeros.evolution.InstanciaJaExiste;
import br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros;

/**
 * conectar-novo (numeros.py:473-542): cria a instância na Evolution, grava o número ('conectando'), sincroniza o webhook
 * e pede o QR. Se gravar ou sincronizar falhar, não deixa nada no bot e exclui a instância criada, só se a Evolution
 * confirmar o token desta criação ({@link #desfazerCriacao}). O token nunca vai para log, banco nem resposta.
 */
@Component
public class CriacaoDeNumero {

	private static final Logger log = LoggerFactory.getLogger("assistente");
	private static final SecureRandom ALEATORIO = new SecureRandom();

	/** O número criado e o QR da resposta (já no formato de qr_saida, ou null). */
	public record Criado(long id, QrCodigo qr) {
	}

	private final ClienteEvolution evolution;
	private final EstadoDasConexoes estado;
	private final MaquinaDeConexao maquina;
	private final RepositorioDeNumeros repositorio;
	private final WebhookDosNumeros webhook;
	private final PortaoDoNumeroNovo portao;

	CriacaoDeNumero(ClienteEvolution evolution, EstadoDasConexoes estado, MaquinaDeConexao maquina,
			RepositorioDeNumeros repositorio, WebhookDosNumeros webhook, PortaoDoNumeroNovo portao) {
		this.portao = portao;
		this.evolution = evolution;
		this.estado = estado;
		this.maquina = maquina;
		this.repositorio = repositorio;
		this.webhook = webhook;
	}

	/**
	 * InstanciaJaExiste se já existe no bot ou na Evolution; ErroEvolution se a Evolution falhar. {@code destino}: as
	 * colunas de destino padrão já validadas (ou null).
	 */
	public Criado conectarNovo(String instancia, String apelido, Destino destino) {
		maquina.exigirDoPerfil(instancia, "criar a instância");
		// A checagem do banco e de "em criação" e a marca são uma seção só: dois pedidos não passam juntos
		estado.naCriacao(() -> {
			if (estado.emCriacao(instancia) || repositorio.instanciaExiste(instancia)) {
				throw new InstanciaJaExiste();
			}
			estado.marcarCriando(instancia);
		});
		// Só desta criação, nunca em log nem banco: no desfazer, prova que a instância é nossa
		String token = novoToken();
		try {
			if (evolution.existe(instancia)) {
				throw new InstanciaJaExiste();
			}
			String qrDaCriacao;
			try {
				qrDaCriacao = evolution.criar(instancia, token);
			}
			catch (ErroEvolution.Licenca | InstanciaJaExiste e) {
				// Licença: nada foi criado. "already in use": a instância é de outro, não pode excluir
				throw e;
			}
			catch (ErroEvolution e) {
				// Timeout, queda ou 5xx: a instância pode ter sido criada mesmo assim, ou outra instalação pode ter criado
				// o mesmo nome nesse meio-tempo: o desfazer confere o token
				desfazerCriacao(instancia, token);
				throw e;
			}
			long id;
			try {
				id = portao.inserirSobOTeto(() -> repositorio.inserirConectando(instancia, apelido, destino));
			}
			catch (InstanciaDuplicada e) {
				desfazerCriacao(instancia, token);
				throw new InstanciaJaExiste();
			}
			catch (RuntimeException e) {
				desfazerCriacao(instancia, token);
				throw e;
			}
			var numero = repositorio.achar(id).orElseThrow();
			// 35b: antes do webhook, que já pode trazer o qrcode.updated
			estado.marcarPareamento(id);
			boolean sincronizado;
			try {
				sincronizado = webhook.sincronizar(instancia);
			}
			catch (RuntimeException e) {
				log.error("Webhook da instância {} não sincronizado: {}", instancia, e.getClass().getSimpleName());
				sincronizado = false;
			}
			if (!sincronizado) {
				estado.removerPareamento(id);
				apagarNumeroCriado(id);
				desfazerCriacao(instancia, token);
				throw new ErroEvolution();
			}
			estado.marcarPareamento(id); // recomeça o prazo depois do webhook
			// A criação já abre a conexão: conta como connect (D1) e o QR dela vale como o último
			estado.marcarConnect(instancia);
			if (qrDaCriacao != null) {
				estado.guardarQr(instancia, qrDaCriacao);
			}
			ResultadoDaConexao r;
			try {
				r = maquina.iniciarConexao(numero, "criação", null, null);
			}
			catch (ErroEvolution e) {
				// O número já está criado e com webhook: o painel pede o QR de novo em /qr
				r = new ResultadoDaConexao("connecting", qrDaCriacao);
			}
			String qr = r.qr();
			if ("open".equals(r.estado())) {
				maquina.marcarConectado(numero);
				qr = null;
			}
			log.info("Instância {} criada e cadastrada como número {}", instancia, id);
			return new Criado(id, maquina.qrSaida(qr));
		}
		finally {
			estado.desmarcarCriando(instancia);
		}
	}

	/** secrets.token_urlsafe(32): 32 bytes aleatórios em base64url sem "=" (43 caracteres). */
	private static String novoToken() {
		byte[] bytes = new byte[32];
		ALEATORIO.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private static boolean mesmoToken(String recebido, String nosso) {
		if (recebido == null || recebido.isEmpty()) {
			return false;
		}
		return MessageDigest.isEqual(recebido.getBytes(StandardCharsets.UTF_8), nosso.getBytes(StandardCharsets.UTF_8));
	}

	private void apagarNumeroCriado(long id) {
		try {
			repositorio.excluir(id);
		}
		catch (RuntimeException e) {
			log.error("Falha ao apagar o número {} ao desfazer a criação", id, e);
		}
	}

	/**
	 * Exclui a instância que esta criação deixou na Evolution. A Evolution é compartilhada com a outra instalação e o
	 * nome não prova de quem é a instância: só exclui se o token que a Evolution devolve for o que esta criação enviou
	 * e a instância não estiver pareada. Na dúvida, não exclui.
	 */
	void desfazerCriacao(String instancia, String tokenDaCriacao) {
		String naoExcluida = "Instância {} não excluída ao desfazer a criação: {} (exclua pelo Manager se for sua)";
		tools.jackson.databind.JsonNode item;
		try {
			item = evolution.buscar(instancia).orElse(null);
		}
		catch (Exception e) {
			log.error(naoExcluida, instancia, "a Evolution não respondeu (" + e.getClass().getSimpleName() + ")");
			return;
		}
		if (item == null) {
			log.error(naoExcluida, instancia, "a Evolution não a listou");
			return;
		}
		if (!mesmoToken(ClienteEvolution.tokenDe(item), tokenDaCriacao)) {
			log.error(naoExcluida, instancia, "não dá para confirmar que foi criada por este bot");
			return;
		}
		var situacao = item.get("connectionStatus");
		if ((situacao != null && situacao.isString() && "open".equals(situacao.asString()))
				|| ClienteEvolution.verdadeiro(item.get("ownerJid"))) {
			log.error(naoExcluida, instancia, "está pareada com um aparelho");
			return;
		}
		boolean excluida;
		try {
			excluida = evolution.excluir(instancia);
		}
		catch (Exception e) {
			log.error(naoExcluida, instancia, e.getClass().getSimpleName());
			return;
		}
		if (excluida) {
			log.info("Instância {} excluída da Evolution (criação desfeita)", instancia);
		}
		else {
			// A Evolution acabou de listá-la: o 404 pode ser a criação ainda em processamento
			log.warn("Instância {}: a Evolution respondeu 404 ao excluir ao desfazer a criação; pode ter ficado uma "
					+ "instância órfã (confira no Manager)", instancia);
		}
	}
}
