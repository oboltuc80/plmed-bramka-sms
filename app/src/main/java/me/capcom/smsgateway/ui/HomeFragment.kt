package me.capcom.smsgateway.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Html
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.URLSpan
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.text.toSpanned
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.setFragmentResultListener
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.capcom.smsgateway.modules.plmed.PlmedStatusService
import me.capcom.smsgateway.BuildConfig
import me.capcom.smsgateway.R
import me.capcom.smsgateway.databinding.FragmentHomeBinding
import me.capcom.smsgateway.helpers.SettingsHelper
import me.capcom.smsgateway.modules.connection.ConnectionService
import me.capcom.smsgateway.modules.events.EventBus
import me.capcom.smsgateway.modules.gateway.GatewayService
import me.capcom.smsgateway.modules.gateway.GatewaySettings
import me.capcom.smsgateway.modules.gateway.events.DeviceRegisteredEvent
import me.capcom.smsgateway.modules.localserver.LocalServerService
import me.capcom.smsgateway.modules.localserver.LocalServerSettings
import me.capcom.smsgateway.modules.localserver.events.IPReceivedEvent
import me.capcom.smsgateway.modules.orchestrator.OrchestratorService
import me.capcom.smsgateway.ui.dialogs.FirstStartDialogFragment
import me.capcom.smsgateway.ui.settings.PlmedPairingFragment
import org.koin.android.ext.android.inject

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private val settingsHelper: SettingsHelper by inject()
    private val localServerSettings: LocalServerSettings by inject()
    private val gatewaySettings: GatewaySettings by inject()
    private val connectionService: ConnectionService by inject()

    private val events: EventBus by inject()

    private val localServerSvc: LocalServerService by inject()
    private val plmedStatus: PlmedStatusService by inject()
    private val gatewaySvc: GatewayService by inject()

    private val orchestratorSvc: OrchestratorService by inject()

    // PL-Med W16-4: prosba o brakujace uprawnienia z ekranu stanu (SMS, Telefon) przy wejsciu na ekran Start
    // (smak 'local'), raz na wejscie - kolejne wejscie po onStop; po odmowie bez ponawiania (onResume wraca po
    // zamknieciu okna systemowego)
    private var permissionsAskedOnEntry = false
    // okno systemowe prosby otwarte (wynik jeszcze nie przyszedl)
    private var permissionsRequestPending = false
    // wynik prosby uruchamia usluge tylko przy prosbie z przycisku Start (requestPermissionsAndStart, jak dotad)
    private var startAfterPermissions = false
    // odmowione, o ktore Android juz nie zapyta (shouldShowRequestPermissionRationale = false po odmowie) -
    // stukniecie w linie problemow otwiera wtedy strone aplikacji w ustawieniach systemu
    private var permissionsDeniedForGood: Set<String> = emptySet()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // PL-Med W16-4: stan prosby po odtworzeniu fragmentu (np. obrot ekranu przy otwartym oknie prosby)
        savedInstanceState?.let {
            permissionsAskedOnEntry = it.getBoolean(STATE_PERMISSIONS_ASKED)
            permissionsRequestPending = it.getBoolean(STATE_PERMISSIONS_PENDING)
            startAfterPermissions = it.getBoolean(STATE_START_AFTER_PERMISSIONS)
        }

        setFragmentResultListener(FirstStartDialogFragment.REQUEST_KEY) { _, data ->
            when (FirstStartDialogFragment.getResult(data)) {
                FirstStartDialogFragment.Result.Canceled -> {
                    Toast.makeText(
                        requireContext(),
                        "Operation cancelled",
                        Toast.LENGTH_SHORT
                    )
                        .show()
                    return@setFragmentResultListener
                }

                FirstStartDialogFragment.Result.SignUp -> requestPermissionsAndStart()

                FirstStartDialogFragment.Result.SignIn -> {
                    val username = FirstStartDialogFragment.getUsername(data)
                    val password = FirstStartDialogFragment.getPassword(data)
                    lifecycleScope.launch {
                        try {
                            gatewaySvc.registerDevice(
                                requireContext(),
                                null,
                                GatewayService.RegistrationMode.WithCredentials(username, password)
                            )
                            requestPermissionsAndStart()
                        } catch (th: Throwable) {
                            Toast.makeText(
                                requireContext(),
                                "Failed to register device: ${th.message}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }

                FirstStartDialogFragment.Result.SignInByCode -> {
                    val code = FirstStartDialogFragment.getCode(data)
                    lifecycleScope.launch {
                        try {
                            gatewaySvc.registerDevice(
                                requireContext(),
                                null,
                                GatewayService.RegistrationMode.WithCode(code)
                            )
                            requestPermissionsAndStart()
                        } catch (th: Throwable) {
                            Toast.makeText(
                                requireContext(),
                                "Failed to register device: ${th.message}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // PL-Med: karta serwera w chmurze tylko w smaku 'cloud'
        binding.cardRemoteServer.isVisible = BuildConfig.CLOUD_ENABLED
        // PL-Med: w smaku 'local' bez przelacznika przy karcie bramki (wylaczony tylko psul start) -
        // karta zawsze rozwinieta, jedyna kontrola to przycisk Uruchom/Zatrzymaj
        if (!BuildConfig.CLOUD_ENABLED) {
            binding.switchUseLocalServer.isVisible = false
            binding.layoutLocalServer.isVisible = true
            // PL-Med: w sieci kliniki adres publiczny jest zawsze "Niedostepny" - recepcja czytala to jako awarie
            binding.labelPublicIP.isVisible = false
            binding.textPublicIP.isVisible = false
            // PL-Med: odsylacz "Polacz z PL-Med" (z dopiskiem) pod logo / pod komunikatem stanu - W8: zawsze
            // widoczny, ponowne parowanie pod reka (W7: tylko przy NOT_PAIRED / PLMED_SILENT, w refreshPlmedStatus).
            // W9: gdy wszystko dziala, ten sam blok pokazuje "Polaczono z PL-Med" (zielone, refreshPlmedStatus)
            binding.layoutPlmedPairLink.isVisible = true
            showPlmedPairLink(connected = false, contactText = null)
            binding.layoutPlmedPairLink.setOnClickListener { openPlmedPairing() }
            parentFragmentManager.addOnBackStackChangedListener(backStackListener)
            // PL-Med W16-4: stukniecie w linie problemow przy braku uprawnien (uklad ekranu bez zmian)
            binding.textPlmedStatus.setOnClickListener { onPlmedStatusClick() }
        }

        // PL-Med: odswiezanie stanu bramki pod karta co 5 s, dopoki widok zyje
        viewLifecycleOwner.lifecycleScope.launch {
            while (isActive) {
                refreshPlmedStatus()
                delay(5000)
            }
        }

        binding.textLocalIP.movementMethod = LinkMovementMethod.getInstance()
        binding.textPublicIP.movementMethod = LinkMovementMethod.getInstance()
        binding.textLocalUsername.movementMethod = LinkMovementMethod.getInstance()
        binding.textLocalPassword.movementMethod = LinkMovementMethod.getInstance()
        binding.textLocalDeviceId.movementMethod = LinkMovementMethod.getInstance()
        binding.textRemoteDeviceId.movementMethod = LinkMovementMethod.getInstance()

        binding.switchAutostart.isChecked = settingsHelper.autostart

        binding.switchAutostart.setOnCheckedChangeListener { _, isChecked ->
            settingsHelper.autostart = isChecked
        }
        binding.switchUseRemoteServer.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked != gatewaySettings.enabled) {
                restartRequiredNotification()
            }

            gatewaySettings.enabled = isChecked
            binding.layoutRemoteServer.isVisible = isChecked
            binding.textConnectionStatus.isVisible = isChecked
        }
        binding.switchUseLocalServer.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked != localServerSettings.enabled) {
                restartRequiredNotification()
            }

            localServerSettings.enabled = isChecked
            binding.layoutLocalServer.isVisible = isChecked
            // PL-Med: logotyp i kolor przycisku Start zaleza od wlaczenia serwera lokalnego
            binding.imageLogo.isVisible = isChecked
            updateStartButton(stateLiveData.value ?: false)
        }

        binding.buttonStart.setOnClickListener {
            val isRunning = stateLiveData.value ?: false
            actionStart(!isRunning)
        }

//        if (settingsHelper.autostart) {
//            actionStart(true)
//        }

        viewLifecycleOwner.lifecycleScope.launch {
            events.collect<DeviceRegisteredEvent.Success> { event ->
                binding.textRemoteAddress.text = getString(R.string.address_is, event.server)

                binding.textRemoteUsername.movementMethod = LinkMovementMethod.getInstance()
                binding.textRemotePassword.movementMethod = LinkMovementMethod.getInstance()

                binding.textRemoteUsername.text = makeCopyableLink(
                    Html
                        .fromHtml(
                            "<a href>${event.login}</a>"
                        )
                )

                binding.textRemotePassword.text = when (event.password) {
                    null -> getString(R.string.password_hidden)
                    else -> makeCopyableLink(
                        Html
                            .fromHtml(
                                "<a href>${event.password}</a>"
                            )
                    )
                }

                // Set Cloud Server Device ID
                binding.textRemoteDeviceId.text = gatewaySettings.deviceId?.let {
                    makeCopyableLink(
                        Html.fromHtml(
                            "<a href>$it</a>"
                        )
                    )
                } ?: getString(R.string.n_a)
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            events.collect<DeviceRegisteredEvent.Failure> { event ->
                binding.textRemoteAddress.text = getString(R.string.address_is, event.server)

                binding.textRemoteUsername.text = getString(R.string.not_registered)
                binding.textRemotePassword.text = getString(R.string.n_a)

                // Set Cloud Server Device ID (even for failure cases)
                binding.textRemoteDeviceId.text = gatewaySettings.deviceId?.let {
                    makeCopyableLink(
                        Html.fromHtml(
                            "<a href>$it</a>"
                        )
                    )
                } ?: getString(R.string.n_a)

                Toast.makeText(
                    requireContext(),
                    getString(R.string.failed_to_register_device, event.reason),
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            events.collect<IPReceivedEvent> { event ->
                binding.textLocalUsername.text = makeCopyableLink(
                    Html.fromHtml(
                        "<a href>${localServerSettings.username}</a>"
                    )
                )
                binding.textLocalPassword.text = makeCopyableLink(
                    Html.fromHtml(
                        "<a href>${localServerSettings.password}</a>"
                    )
                )

                binding.textLocalIP.text = event.localIP?.let {
                    makeCopyableLink(
                        Html.fromHtml(
                            getString(
                                R.string.settings_local_address_is,
                                event.localIP,
                                localServerSettings.port
                            )
                        )
                    )

                } ?: getString(R.string.not_available)

                binding.textPublicIP.text = event.publicIP?.let {
                    makeCopyableLink(
                        Html.fromHtml(
                            getString(
                                R.string.settings_public_address_is,
                                event.publicIP,
                                localServerSettings.port
                            )
                        )
                    )
                } ?: getString(R.string.not_available)

                // Set Local Server Device ID
                binding.textLocalDeviceId.text = localServerSettings.deviceId?.let {
                    makeCopyableLink(
                        Html.fromHtml(
                            "<a href>$it</a>"
                        )
                    )
                } ?: getString(R.string.n_a)
            }
        }

        stateLiveData.observe(viewLifecycleOwner) { isRunning ->
            updateStartButton(isRunning)
        }

        connectionService.status.observe(viewLifecycleOwner) {
            binding.textConnectionStatus.apply {
                isVisible = binding.switchUseRemoteServer.isChecked
                isEnabled = it
                text = when (it) {
                    true -> context.getString(R.string.internet_connection_available)
                    false -> context.getString(R.string.internet_connection_unavailable)
                }
            }
        }
    }

    private fun makeCopyableLink(source: Spanned): Spanned {
        val builder = SpannableStringBuilder(source)
        val spans = builder.getSpans(0, builder.length, URLSpan::class.java)
        for (span in spans) {
            val innerText = builder.subSequence(
                builder.getSpanStart(span),
                builder.getSpanEnd(span)
            ).toString()
            val clickableSpan = object : ClickableSpan() {

                override fun onClick(widget: View) {
                    val clipboard = requireContext().getSystemService(
                        Context.CLIPBOARD_SERVICE
                    ) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("", innerText))
                    if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2)
                        Toast.makeText(context, R.string.copied_to_clipboard, Toast.LENGTH_SHORT)
                            .show()
                }
            }
            builder.setSpan(
                clickableSpan,
                builder.getSpanStart(span),
                builder.getSpanEnd(span),
                builder.getSpanFlags(span)
            )
            builder.removeSpan(span)
        }

        return builder.toSpanned()
    }

    override fun onResume() {
        super.onResume()

        binding.switchUseRemoteServer.isChecked = gatewaySettings.enabled
        // PL-Med: w smaku 'local' przelacznika nie ma; logo pokazuje/ukrywa wylacznie refreshPlmedStatus
        // (upstream: switchUseLocalServer.isChecked ustawiany bez warunku)
        if (BuildConfig.CLOUD_ENABLED) {
            binding.switchUseLocalServer.isChecked = localServerSettings.enabled
            binding.imageLogo.isVisible = localServerSettings.enabled
        } else {
            syncAutostartSwitch()
            askMissingPermissionsOnEntry()
        }
    }

    override fun onStop() {
        super.onStop()
        // PL-Med W16-4: wyjscie z ekranu (inna zakladka, inna aplikacja, wygaszenie) - kolejne wejscie znow prosi;
        // przy otwartym oknie prosby bez zmiany (inaczej odmowa i powrot dalyby druga prosbe)
        if (!permissionsRequestPending) permissionsAskedOnEntry = false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_PERMISSIONS_ASKED, permissionsAskedOnEntry)
        outState.putBoolean(STATE_PERMISSIONS_PENDING, permissionsRequestPending)
        outState.putBoolean(STATE_START_AFTER_PERMISSIONS, startAfterPermissions)
    }

    // PL-Med W16-4: systemowa prosba o brakujace uprawnienia ekranu stanu - raz na wejscie na ekran Start
    private fun askMissingPermissionsOnEntry() {
        if (permissionsAskedOnEntry || permissionsRequestPending) return
        val missing = PlmedStatusService.missingStatusPermissions(requireContext())
        if (missing.isEmpty()) return
        permissionsAskedOnEntry = true
        launchPermissionsRequest(missing, startAfter = false)
    }

    // PL-Med W16-4: stukniecie w linie problemow - gdy brakuje uprawnien: prosba systemowa, a gdy Android juz
    // nie pokazuje okna (trwala odmowa) - strona aplikacji w ustawieniach systemu; inne problemy - bez akcji
    private fun onPlmedStatusClick() {
        if (permissionsRequestPending) return
        val missing = PlmedStatusService.missingStatusPermissions(requireContext())
        if (missing.isEmpty()) return
        if (missing.any { it in permissionsDeniedForGood }) {
            openAppSettings()
        } else {
            launchPermissionsRequest(missing, startAfter = false)
        }
    }

    private fun openAppSettings() {
        val ctx = requireContext()
        try {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", ctx.packageName, null)
                )
            )
        } catch (e: ActivityNotFoundException) {
            Log.w(javaClass.name, "No application details settings screen", e)
        }
    }

    private fun launchPermissionsRequest(permissions: List<String>, startAfter: Boolean) {
        startAfterPermissions = startAfter
        permissionsRequestPending = true
        permissionsRequest.launch(permissions.toTypedArray())
    }

    // PL-Med: ten sam ekran co Ustawienia -> "Polacz z PL-Med..." (PlmedPairingFragment), otwierany tak jak
    // podekrany ustawien (PreferenceFragmentCompat: replace w kontenerze strony + stos powrotu) - nakladka
    // na zakladce Start, Wstecz wraca na Start. W9-1: wspolna droga PlmedPairingFragment.open (nazwany wpis
    // na stosie - po udanym parowaniu ekran zamyka sie sam); W7: transakcja tutaj, tag "plmed_pairing_from_home"
    private fun openPlmedPairing() {
        PlmedPairingFragment.open(this)
    }

    // PL-Med: po zamknieciu ekranu parowania otwartego z odsylacza HomeFragment nie przechodzi przez onResume.
    // W9-1: po powrocie z parowania (takze z Ustawien) stan pod logo od razu, bez czekania na cykl 5 s
    private val backStackListener = FragmentManager.OnBackStackChangedListener {
        syncAutostartSwitch()
        refreshPlmedStatusNow()
    }

    private fun refreshPlmedStatusNow() {
        val owner = viewLifecycleOwnerLiveData.value ?: return
        owner.lifecycleScope.launch { refreshPlmedStatus() }
    }

    // PL-Med: parowanie z PL-Med wlacza autostart (PlmedPairingService) - przelacznik na ekranie Start
    // byl ustawiany tylko przy tworzeniu widoku i po powrocie z parowania pokazywalby stary stan
    private fun syncAutostartSwitch() {
        val b = _binding ?: return
        val autostart = settingsHelper.autostart
        if (b.switchAutostart.isChecked != autostart) {
            b.switchAutostart.isChecked = autostart
        }
    }

    private fun actionStart(start: Boolean) {
        if (start) {
            if (gatewaySettings.enabled
                && gatewaySettings.registrationInfo == null
            ) {
                cloudFirstStart()
                return
            }

            requestPermissionsAndStart()
        } else {
            stop()
        }
    }

    private fun cloudFirstStart() {
        FirstStartDialogFragment.newInstance()
            .show(parentFragmentManager, "signin")
    }

    private fun stop() {
        orchestratorSvc.stop(requireContext())
    }

    private fun start() {
        orchestratorSvc.start(requireContext().applicationContext, false)
    }

    private fun requestPermissionsAndStart() {
        val permissionsRequired =
            listOf(
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.READ_SMS,
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.SEND_SMS,
                Manifest.permission.RECEIVE_MMS,
                Manifest.permission.READ_PHONE_NUMBERS.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU },
            )
                .filterNotNull()
                .filter {
                    ContextCompat.checkSelfPermission(
                        requireContext(),
                        it
                    ) != PackageManager.PERMISSION_GRANTED
                }

        if (permissionsRequired.isEmpty()) {
            start()
            return
        }

        launchPermissionsRequest(permissionsRequired, startAfter = true)
    }

    private fun restartRequiredNotification() {
        if (this.stateLiveData.value != true) {
            return
        }

        Toast.makeText(
            requireContext(),
            getString(R.string.to_apply_the_changes_restart_the_app_using_the_button_below),
            Toast.LENGTH_SHORT
        ).show()
    }

    private val permissionsRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        // PL-Med W16-4: wynik prosby z wejscia na ekran i ze stukniecia - tylko stan; usluga startuje wylacznie
        // po prosbie z przycisku Start (jak dotad)
        permissionsRequestPending = false
        permissionsDeniedForGood = result
            .filter { (permission, granted) -> !granted && !shouldShowRequestPermissionRationale(permission) }
            .keys
        if (!BuildConfig.CLOUD_ENABLED) refreshPlmedStatusNow()
        if (!startAfterPermissions) return@registerForActivityResult
        startAfterPermissions = false

        if (result.values.all { it }) {
            // Permission is granted. Continue the action or workflow in your
            // app.
            Log.d(javaClass.name, "Permissions granted")
        } else {
            Toast.makeText(
                requireContext(),
                "Not all permissions granted, some features may not work",
                Toast.LENGTH_SHORT
            )
                .show()
        }

        start()
    }

    // PL-Med: stan pod karta — logotyp gdy wszystko gra, inaczej czerwona lista problemow
    private suspend fun refreshPlmedStatus() {
        val ctx = context ?: return
        val state = try {
            plmedStatus.screenState(ctx.applicationContext)
        } catch (e: Throwable) {
            return
        }
        val status = state.status
        val b = _binding ?: return
        val enabled = localServerSettings.enabled
        b.imageLogo.isVisible = enabled && status.ok
        b.textPlmedStatus.isVisible = enabled && !status.ok
        b.textPlmedStatus.text = status.problems.joinToString("\n") { "\u26A0 " + it.text }
        b.textPlmedHint.isVisible = enabled && status.ok && status.hints.isNotEmpty()
        b.textPlmedHint.text = status.hints.joinToString("\n") { "\u2139 " + it.text }
        // PL-Med W9: czas kontaktu z PL-Med z kontaktu do oceny telefonu (W9-4: w 'local' dowolny); w stanie
        // "polaczono" jest w dopisku pod "Polaczono z PL-Med" - osobna linia znika (inaczej trzy linie o tym samym)
        // (W8: b.textPlmedContact.isVisible = enabled && status.ok && lastPlmedRequestAt != null)
        val connected = !BuildConfig.CLOUD_ENABLED && enabled && state.connected
        val duration = state.contactAt?.let { PlmedStatusService.formatDuration(ctx, status.now - it) }
        b.textPlmedContact.isVisible = enabled && status.ok && !connected && duration != null
        if (duration != null) {
            b.textPlmedContact.text = getString(R.string.plmed_status_plmed_ok, duration)
        }
        if (!BuildConfig.CLOUD_ENABLED) {
            showPlmedPairLink(connected, duration?.let { getString(R.string.plmed_pair_link_ok_sub, it) })
        }
        val parts = mutableListOf<String>()
        status.lastStartedAt?.let {
            parts += getString(R.string.plmed_started_at, PlmedStatusService.formatMoment(ctx, it))
        }
        status.lastStoppedAt?.let {
            parts += getString(R.string.plmed_stopped_at, PlmedStatusService.formatMoment(ctx, it))
        }
        b.textServiceStateTime.text = parts.joinToString("  \u00B7  ")
    }

    // PL-Med W9: blok pod logo - dwa stany, ten sam obszar dotyku (min. 48 dp) i to samo klikniecie (parowanie):
    //  - "polaczono" (PlmedStatusService.ScreenState.connected): zielone pogrubione plmed_pair_link_ok (ze znakiem
    //    odhaczenia) bez podkreslenia, pod nim szary dopisek plmed_pair_link_ok_sub z czasem kontaktu [contactText],
    //  - kazdy inny: niebieski podkreslony odsylacz "Polacz z PL-Med" + "sparuj telefon z komputerem" (W8)
    private fun showPlmedPairLink(connected: Boolean, contactText: String?) {
        val b = _binding ?: return
        val ctx = context ?: return
        val link = b.textPlmedPairLink
        val sub = contactText?.takeIf { connected }
        val ok = sub != null
        link.setText(if (ok) R.string.plmed_pair_link_ok else R.string.plmed_pair_link)
        link.setTextColor(ContextCompat.getColor(ctx, if (ok) R.color.plmed_ok else R.color.plmed_link))
        link.setTypeface(null, if (ok) Typeface.BOLD else Typeface.NORMAL)
        link.paintFlags = if (ok) {
            link.paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
        } else {
            link.paintFlags or Paint.UNDERLINE_TEXT_FLAG
        }
        b.textPlmedPairLinkSub.text = sub ?: getString(R.string.plmed_pair_link_sub)
    }

    // PL-Med: kolor przycisku Start/Stop: czerwony gdy usluga dziala, zielony (jak przelacznik) gdy serwer
    // lokalny wlaczony a usluga stoi, szary gdy serwer lokalny wylaczony - szary tylko w smaku 'cloud',
    // w 'local' LocalServerSettings.enabled jest zawsze true
    // (upstream: tekst + kolor red_800/grey_700 ustawiane wprost w obserwatorze stateLiveData)
    private fun updateStartButton(isRunning: Boolean) {
        val enabled = localServerSettings.enabled || gatewaySettings.enabled
        binding.buttonStart.apply {
            text = getString(
                if (isRunning) R.string.button_stop_service
                else R.string.button_start_service
            )
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(
                    requireContext(),
                    when {
                        isRunning -> R.color.red_800
                        enabled -> R.color.teal_200
                        else -> R.color.grey_700
                    }
                )
            )
        }
    }

    private val stateLiveData by lazy {
        object : MediatorLiveData<Boolean>() {
            private var gatewayStatus = false
            private var localServerStatus = false

            init {
                addSource(gatewaySvc.isActiveLiveData(requireContext())) {
                    gatewayStatus = it

                    value = gatewayStatus || localServerStatus
                }
                addSource(localServerSvc.isActiveLiveData(requireContext())) {
                    localServerStatus = it

                    value = gatewayStatus || localServerStatus
                }
            }
        }
    }

    override fun onDestroyView() {
        parentFragmentManager.removeOnBackStackChangedListener(backStackListener)
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val STATE_PERMISSIONS_ASKED = "plmed_permissions_asked"
        private const val STATE_PERMISSIONS_PENDING = "plmed_permissions_pending"
        private const val STATE_START_AFTER_PERMISSIONS = "plmed_start_after_permissions"

        @JvmStatic
        fun newInstance() =
            HomeFragment()
    }
}