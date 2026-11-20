package br.com.confirmia.assistente.numeros;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.nucleo.ComCorpoJson;
import br.com.confirmia.assistente.nucleo.ErroHttp;
import br.com.confirmia.assistente.nucleo.Erros;
import br.com.confirmia.assistente.nucleo.ExigePermissao;
import br.com.confirmia.assistente.nucleo.Perfil;
import br.com.confirmia.assistente.nucleo.Pydantic;
import br.com.confirmia.assistente.numeros.banco.DestinosDeNumero;
import br.com.confirmia.assistente.numeros.banco.ErroDeRegra;
import br.com.confirmia.assistente.numeros.banco.GanchoNumeroCriado;
import br.com.confirmia.assistente.numeros.banco.InstanciaDuplicada;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.NumeroComConversas;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.numeros.banco.SaidaDoNumero;
import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;
import br.com.confirmia.assistente.numeros.evolution.ErroEvolution;
import br.com.confirmia.assistente.numeros.conexao.CriacaoDeNumero;
import br.com.confirmia.assistente.numeros.conexao.EstadoDasConexoes;
import br.com.confirmia.assistente.numeros.conexao.MaquinaDeConexao;
import br.com.confirmia.assistente.numeros.evolution.InstanciaJaExiste;
import br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * /api/numeros (rotas.py:1637-1858): listar, cadastrar, atualizar, excluir, sincronizar o webhook, status e
 * desconectar. Nenhuma transação nem conexão fica aberta durante a chamada à Evolution.
 */
@RestController
class NumerosController {

	private static final Logger log = LoggerFactory.getLogger("assistente");
	private static final String ROTA = "/api/numeros";
	private static final String OUTRO_PERFIL = "A conexão deste número é do outro perfil: esta instalação não a opera";
	private static final Map<String, String> STATUS_DA_EVOLUTION = Map.of("open", "conectado", "connecting",
			"conectando", "close", "desconectado");
	private static final Pattern TELEFONE = Pattern.compile("([0-9]{8,20})(?::[0-9]+)?@s\\.whatsapp\\.net");
	private static final Pattern LID = Pattern.compile("([0-9]{1,30})(?::[0-9]+)?@lid");

	private final RepositorioDeNumeros repositorio;
	private final DestinosDeNumero destinos;
	private final GanchoNumeroCriado gancho;
	private final ClienteEvolution evolution;
	private final WebhookDosNumeros webhook;
	private final EstadoDasConexoes estado;
	private final MaquinaDeConexao maquina;
	private final CriacaoDeNumero criacao;
	private final Perfil perfil;

	NumerosController(RepositorioDeNumeros repositorio, DestinosDeNumero destinos, GanchoNumeroCriado gancho,
			ClienteEvolution evolution, WebhookDosNumeros webhook, EstadoDasConexoes estado, MaquinaDeConexao maquina,
			CriacaoDeNumero criacao, Perfil perfil) {
		this.repositorio = repositorio;
		this.destinos = destinos;
		this.gancho = gancho;
		this.evolution = evolution;
		this.webhook = webhook;
		this.estado = estado;
		this.maquina = maquina;
		this.criacao = criacao;
		this.perfil = perfil;
	}

	// --- erros desta rota ---

	@ExceptionHandler(ErroEvolution.class)
	ResponseEntity<Map<String, Object>> falhaDaEvolution(ErroEvolution erro) {
		return resposta502(erro.codigo());
	}

	@ExceptionHandler(ErroDeRegra.class)
	ResponseEntity<Map<String, String>> regra(ErroDeRegra erro) {
		return ResponseEntity.status(erro.status()).contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("detail", erro.detail()));
	}

	private static ResponseEntity<Map<String, Object>> resposta502(String codigo) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("ok", false);
		corpo.put("erro", codigo);
		return ResponseEntity.status(HttpStatus.BAD_GATEWAY).contentType(MediaType.APPLICATION_JSON).body(corpo);
	}

	// --- rotas ---

	@GetMapping(ROTA)
	@ExigePermissao(funcao = "numeros", nivel = "ver")
	Object listar() {
		return repositorio.listar().stream().map(this::saida).collect(Collectors.toList());
	}

	@PostMapping(ROTA)
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> cadastrar(HttpServletRequest requisicao) {
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		var corpo = ModelosDeNumero.lerNumeroIn(corpoJson, erros);
		erros.lancarSeHouver();

		recusarInstanciaDeOutroPerfil(corpo.instancia());
		if (corpo.destino() != null) {
			destinos.validar(corpo.destino(), perfil.atendimento());
		}
		long id;
		// D6: a checagem do banco e de "em criação" e o INSERT são uma seção só (o Python não tem await no meio)
		synchronized (estado.criacao) {
			if (repositorio.instanciaExiste(corpo.instancia())) {
				throw new ErroHttp(409, "Conexão já cadastrada");
			}
			// conectar-novo em andamento com o mesmo nome: a instância é a que ele está criando
			if (estado.emCriacao(corpo.instancia())) {
				throw new ErroHttp(409, "Conexão sendo criada pelo painel");
			}
			try {
				id = repositorio.inserir(corpo.instancia(), corpo.apelido(), corpo.destino());
			}
			catch (InstanciaDuplicada duplicada) {
				throw new ErroHttp(409, "Conexão já cadastrada");
			}
		}
		gancho.numeroCriado(id, perfil.atendimento());
		boolean sincronizado = webhook.sincronizar(corpo.instancia());
		var saida = saida(repositorio.achar(id).orElseThrow());
		saida.put("webhook_sincronizado", sincronizado);
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(saida);
	}

	@PostMapping(ROTA + "/conectar-novo")
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> conectarNovo(HttpServletRequest requisicao) {
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		var corpo = ModelosDeNumero.lerNumeroIn(corpoJson, erros);
		erros.lancarSeHouver();

		recusarInstanciaDeOutroPerfil(corpo.instancia());
		if (corpo.destino() != null) {
			destinos.validar(corpo.destino(), perfil.atendimento());
		}
		CriacaoDeNumero.Criado criado;
		try {
			criado = criacao.conectarNovo(corpo.instancia(), corpo.apelido(), corpo.destino());
		}
		catch (InstanciaJaExiste jaExiste) {
			throw new ErroHttp(409, "Conexão já existe no assistente ou no serviço de WhatsApp: se ela foi criada fora do "
					+ "painel, cadastre-a em POST /api/numeros");
		}
		gancho.numeroCriado(criado.id(), perfil.atendimento());
		var resposta = new LinkedHashMap<String, Object>();
		resposta.put("numero", saida(numeroExistente(criado.id())));
		resposta.put("qr", criado.qr());
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(resposta);
	}

	@GetMapping(ROTA + "/{id}/qr")
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	Map<String, Object> qr(@PathVariable("id") String idBruto) {
		Numero numero = numeroDoPerfil(idDoCaminho(idBruto), "pedir o QR");
		return maquina.qrDoNumero(numero);
	}

	@PostMapping(ROTA + "/{id}/reconectar")
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	Map<String, Object> reconectar(@PathVariable("id") String idBruto) {
		Numero numero = numeroDoPerfil(idDoCaminho(idBruto), "reconectar");
		return maquina.reconectar(numero);
	}

	@PatchMapping(ROTA + "/{id}")
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> atualizar(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = idDoCaminho(erros, idBruto);
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		var campos = ModelosDeNumero.lerNumeroUpdate(corpoJson, erros);
		erros.lancarSeHouver();

		numeroExistente(id);
		if (campos.destino().enviado() && campos.destino().valor() != null) {
			destinos.validar(campos.destino().valor(), perfil.atendimento());
		}
		repositorio.atualizar(id, campos);
		return saida(numeroExistente(id));
	}

	@PostMapping(ROTA + "/{id}/sincronizar-webhook")
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	ResponseEntity<Map<String, Object>> sincronizar(@PathVariable("id") String idBruto) {
		Numero numero = numeroDoPerfil(idDoCaminho(idBruto), "sincronizar o webhook");
		if (webhook.sincronizar(numero.instancia())) {
			return ResponseEntity.ok(Map.of("ok", true));
		}
		return resposta502(ErroEvolution.INDISPONIVEL);
	}

	@GetMapping(ROTA + "/{id}/status")
	@ExigePermissao(funcao = "numeros", nivel = "ver")
	Map<String, Object> status(@PathVariable("id") String idBruto) {
		Numero numero = numeroDoPerfil(idDoCaminho(idBruto), "consultar o status");
		String status = STATUS_DA_EVOLUTION.get(evolution.estado(numero.instancia()));
		String telefone = null;
		String lid = null;
		if ("conectado".equals(status) && (numero.telefone() == null || numero.telefone().isEmpty())) {
			String dono = null;
			try {
				var instancia = evolution.buscar(numero.instancia());
				if (instancia.isPresent() && instancia.get().get("ownerJid") != null
						&& instancia.get().get("ownerJid").isString()) {
					dono = instancia.get().get("ownerJid").asString();
				}
			}
			catch (ErroEvolution erro) {
				// Sem o telefone, o status ainda vale
			}
			if (dono != null) {
				var t = TELEFONE.matcher(dono);
				var l = LID.matcher(dono);
				telefone = t.matches() ? t.group(1) : null;
				lid = l.matches() ? l.group(1) + "@lid" : null;
			}
		}
		if (status != null) {
			repositorio.atualizarStatus(numero.id(), status, telefone, lid);
			if (status.equals("conectado")) {
				// Só tira o pareamento: a marca de sessão encerrada não sai aqui (numeros.py:593-594, D8)
				estado.removerPareamento(numero.id());
			}
		}
		Numero atual = numeroExistente(numero.id());
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("status", atual.status());
		corpo.put("telefone", atual.telefone());
		corpo.put("status_em", atual.statusEm());
		return corpo;
	}

	@PostMapping(ROTA + "/{id}/desconectar")
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	Map<String, Object> desconectar(@PathVariable("id") String idBruto) {
		Numero numero = numeroDoPerfil(idDoCaminho(idBruto), "desconectar");
		// A Evolution primeiro, depois a memória, depois o banco: com a Evolution fora nada é gravado
		evolution.desconectar(numero.instancia());
		estado.aposDesconectar(numero.id(), numero.instancia());
		repositorio.atualizarStatus(numero.id(), "desconectado", null, null);
		return saida(numeroExistente(numero.id()));
	}

	@DeleteMapping(ROTA + "/{id}")
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	Object excluir(@PathVariable("id") String idBruto) {
		Numero numero = numeroDoPerfil(idDoCaminho(idBruto), "excluir");
		if (numero.principal()) {
			throw new ErroHttp(409, "O número principal não pode ser excluído");
		}
		if (numero.conversas() > 0) {
			throw new ErroHttp(409, "O número tem conversas: desative-o (PATCH ativo=false) em vez de excluir");
		}
		evolution.excluir(numero.instancia());
		estado.removerPareamento(numero.id());
		estado.esquecer(numero);
		try {
			repositorio.excluir(numero.id());
		}
		catch (NumeroComConversas conversas) {
			throw new ErroHttp(409, "O número ganhou conversas durante a exclusão: a conexão saiu do serviço de "
					+ "WhatsApp, desative-o (PATCH ativo=false)");
		}
		log.info("Número {} (instância {}) excluído", numero.id(), numero.instancia());
		return Map.of("ok", true);
	}

	// --- apoio ---

	private static long idDoCaminho(String bruto) {
		var erros = new Erros();
		Long id = idDoCaminho(erros, bruto);
		erros.lancarSeHouver();
		return id;
	}

	private static Long idDoCaminho(Erros erros, String bruto) {
		return Pydantic.inteiroDoCaminho(erros, "id", bruto, 1, Long.MAX_VALUE);
	}

	private Numero numeroExistente(long id) {
		return repositorio.achar(id).orElseThrow(() -> new ErroHttp(404, "Número não encontrado"));
	}

	/** Como numeroExistente, mas 409 se a instância for do outro perfil: nada que toque a Evolution roda sobre ela. */
	private Numero numeroDoPerfil(long id, String acao) {
		Numero numero = numeroExistente(id);
		if (!perfil.daInstancia(numero.instancia())) {
			log.error("Instância {} é do outro perfil (o atendimento só opera {}*): {} ignorado", numero.instancia(),
					Perfil.PREFIXO_INSTANCIA_ATENDIMENTO, acao);
			throw new ErroHttp(409, OUTRO_PERFIL);
		}
		return numero;
	}

	private void recusarInstanciaDeOutroPerfil(String instancia) {
		if (perfil.daInstancia(instancia)) {
			return;
		}
		String prefixo = Perfil.PREFIXO_INSTANCIA_ATENDIMENTO;
		if (perfil.atendimento()) {
			throw new ErroDeRegra(422, "No atendimento, o identificador da conexão começa por '" + prefixo + "'");
		}
		throw new ErroDeRegra(422, "Conexões " + prefixo + "* são do atendimento: use outro identificador");
	}

	/** numero_saida: motivo, proxima_tentativa e aviso vêm da situação em memória (numeros.situacao). */
	private Map<String, Object> saida(Numero n) {
		return SaidaDoNumero.saida(n, maquina.situacao(n));
	}
}
