package com.jugos_jaco_app.ui.payments;

import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Pair;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.android.volley.NetworkResponse;
import com.android.volley.Request;
import com.android.volley.VolleyError;
import com.android.volley.toolbox.JsonObjectRequest;
import com.google.android.material.datepicker.CalendarConstraints;
import com.google.android.material.datepicker.DateValidatorPointBackward;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.snackbar.Snackbar;
import com.jugos_jaco_app.databinding.FragmentPaymentsBinding;
import com.jugos_jaco_app.ui.adapters.SellerPaymentAdapter;
import com.jugos_jaco_app.ui.clients.ClientsFragment;
import com.jugos_jaco_app.ui.models.Payment;
import com.jugos_jaco_app.ui.utilities.DateFormats;
import com.jugos_jaco_app.ui.utilities.MoneyFormat;
import com.jugos_jaco_app.ui.utilities.Utilities;
import com.jugos_jaco_app.ui.utilities.VolleySingleton;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Abonos del vendedor en un rango de fechas (GET account-receivable/payments).
 * Recibe opcionalmente {@link #ARG_START_DATE} y {@link #ARG_END_DATE} (yyyy-MM-dd);
 * sin argumentos muestra los abonos de hoy.
 */
public class PaymentsFragment extends Fragment {

    public static final String ARG_START_DATE = "start_date";
    public static final String ARG_END_DATE = "end_date";

    /** Mismo límite que valida la API. */
    private static final int MAX_RANGE_DAYS = 31;
    private static final String TAG = "PaymentsFragment";
    private static final String RANGE_PICKER_TAG = "payments_range_picker";

    private FragmentPaymentsBinding binding;
    private SellerPaymentAdapter adapter;
    private String startDate;
    private String endDate;

    /** Solo se aplica la respuesta de la última petición (descarta respuestas viejas). */
    private int requestSequence = 0;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        binding = FragmentPaymentsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        restoreRange(savedInstanceState);

        adapter = new SellerPaymentAdapter();
        binding.rvPayments.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvPayments.setAdapter(adapter);

        binding.btnSelectRange.setOnClickListener(v -> showRangePicker());
        binding.btnRetry.setOnClickListener(v -> loadPayments());

        renderDateRange();
        loadPayments();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(ARG_START_DATE, startDate);
        outState.putString(ARG_END_DATE, endDate);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    private void restoreRange(@Nullable Bundle savedInstanceState) {
        Bundle source = savedInstanceState != null ? savedInstanceState : getArguments();
        String today = DateFormats.todayApiDate();
        startDate = source != null ? source.getString(ARG_START_DATE) : null;
        endDate = source != null ? source.getString(ARG_END_DATE) : null;
        if (startDate == null) {
            startDate = today;
        }
        if (endDate == null) {
            endDate = startDate;
        }
    }

    private void showRangePicker() {
        // El picker trabaja con medianoche UTC; "hoy" se calcula con la zona del
        // dispositivo y se convierte, para no habilitar mañana en la noche local.
        long todaySelection = DateFormats.toPickerSelection(DateFormats.todayApiDate());
        CalendarConstraints constraints = new CalendarConstraints.Builder()
                .setEnd(todaySelection)
                .setValidator(DateValidatorPointBackward.before(todaySelection))
                .build();

        MaterialDatePicker<Pair<Long, Long>> picker = MaterialDatePicker.Builder.dateRangePicker()
                .setTitleText("Rango de fechas (máximo " + MAX_RANGE_DAYS + " días)")
                .setSelection(new Pair<>(
                        DateFormats.toPickerSelection(startDate),
                        DateFormats.toPickerSelection(endDate)))
                .setCalendarConstraints(constraints)
                .build();

        picker.addOnPositiveButtonClickListener(selection -> {
            if (binding == null || selection == null || selection.first == null || selection.second == null) {
                return;
            }
            String newStart = DateFormats.fromPickerSelection(selection.first);
            String newEnd = DateFormats.fromPickerSelection(selection.second);

            if (DateFormats.daysBetweenInclusive(newStart, newEnd) > MAX_RANGE_DAYS) {
                Snackbar.make(binding.getRoot(),
                        "El rango no puede superar " + MAX_RANGE_DAYS + " días.",
                        Snackbar.LENGTH_LONG).show();
                return;
            }

            startDate = newStart;
            endDate = newEnd;
            renderDateRange();
            loadPayments();
        });

        picker.show(getChildFragmentManager(), RANGE_PICKER_TAG);
    }

    private void loadPayments() {
        if (binding == null) {
            return;
        }
        final int sequence = ++requestSequence;
        showLoading();

        String url = Utilities.URL + "account-receivable/payments?start_date=" + startDate
                + "&end_date=" + endDate;
        // Se lee aquí: getHeaders() corre más tarde, cuando el fragment ya podría no existir.
        final String authorization = ClientsFragment.getAuthorizationHeader(requireContext());

        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.GET,
                url,
                null,
                response -> {
                    if (binding == null || sequence != requestSequence) {
                        return;
                    }
                    try {
                        showPayments(parsePayments(response.getJSONArray("data")));
                    } catch (JSONException e) {
                        Log.e(TAG, "Respuesta de abonos inválida", e);
                        showError("No se pudo leer la respuesta del servidor.");
                    }
                },
                error -> {
                    if (binding == null || sequence != requestSequence) {
                        return;
                    }
                    Log.w(TAG, "Error al cargar abonos", error);
                    showError(messageFor(error));
                }
        ) {
            @Override
            public Map<String, String> getHeaders() {
                Map<String, String> headers = new HashMap<>();
                headers.put("Authorization", authorization);
                headers.put("Accept", "application/json");
                return headers;
            }
        };

        VolleySingleton.getInstance(requireContext()).addToRequestQueue(request);
    }

    private static List<Payment> parsePayments(JSONArray data) throws JSONException {
        List<Payment> payments = new ArrayList<>();
        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.getJSONObject(i);
            Payment payment = new Payment(
                    item.getInt("id"),
                    item.getDouble("amount"),
                    item.optDouble("balance_after_payment", 0),
                    item.optString("payment_date"),
                    nullableString(item, "payment_method"));
            payment.setAccountReceivableId(item.isNull("account_receivable_id")
                    ? null : item.optInt("account_receivable_id"));
            payment.setAccountReceivableName(nullableString(item, "account_receivable_name"));
            payment.setClientName(nullableString(item, "client_name"));
            payment.setBusinessName(nullableString(item, "business_name"));
            payments.add(payment);
        }
        return payments;
    }

    /** optString devuelve "null" para un null de JSON; aquí se devuelve null de verdad. */
    @Nullable
    private static String nullableString(JSONObject item, String key) {
        return item.isNull(key) ? null : item.optString(key);
    }

    private static String messageFor(VolleyError error) {
        NetworkResponse response = error.networkResponse;
        if (response == null) {
            return "Sin conexión. Revisa tu internet e intenta de nuevo.";
        }
        switch (response.statusCode) {
            case 401:
                return "Tu sesión expiró. Vuelve a iniciar sesión.";
            case 422:
                return "El rango de fechas no es válido (máximo " + MAX_RANGE_DAYS + " días, sin fechas futuras).";
            default:
                return "No se pudieron cargar los abonos (error " + response.statusCode + ").";
        }
    }

    private void renderDateRange() {
        String start = DateFormats.apiToDisplay(startDate);
        String end = DateFormats.apiToDisplay(endDate);
        binding.tvDateRange.setText(startDate.equals(endDate) ? start : start + " – " + end);
    }

    private void showLoading() {
        binding.progressBar.setVisibility(View.VISIBLE);
        binding.rvPayments.setVisibility(View.GONE);
        binding.layoutEmptyState.setVisibility(View.GONE);
        binding.layoutErrorState.setVisibility(View.GONE);
        binding.tvPaymentsTotal.setText("—");
        binding.tvPaymentsCount.setText("—");
    }

    private void showPayments(List<Payment> payments) {
        double total = 0;
        for (Payment payment : payments) {
            total += payment.getAmount();
        }
        adapter.submitList(payments);

        binding.progressBar.setVisibility(View.GONE);
        binding.layoutErrorState.setVisibility(View.GONE);
        binding.tvPaymentsTotal.setText(MoneyFormat.lempiras(total));
        binding.tvPaymentsCount.setText(String.format(Locale.US, "%d", payments.size()));
        binding.rvPayments.setVisibility(payments.isEmpty() ? View.GONE : View.VISIBLE);
        binding.layoutEmptyState.setVisibility(payments.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showError(String message) {
        binding.progressBar.setVisibility(View.GONE);
        binding.rvPayments.setVisibility(View.GONE);
        binding.layoutEmptyState.setVisibility(View.GONE);
        binding.tvErrorMessage.setText(message);
        binding.layoutErrorState.setVisibility(View.VISIBLE);
        binding.tvPaymentsTotal.setText("—");
        binding.tvPaymentsCount.setText("—");
    }
}
